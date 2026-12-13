package com.reman.lock.battery

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.reman.lock.R
import com.reman.lock.policy.PackageEnforcementReceiver
import com.reman.lock.storage.DeviceProtectedStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL

class BatteryMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var nagJob: Job? = null
    private var currentRingtone: Ringtone? = null
    private var lastState: BatteryComplianceState = BatteryComplianceState.NORMAL
    private var lastLevel: Int = 100

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_BATTERY_CHANGED) {
                handleBatteryIntent(intent)
            }
        }
    }

    private val packageReceiver = PackageEnforcementReceiver()

    override fun onCreate() {
        super.onCreate()
        ensureChannels()
        startForegroundCompat(buildMonitorNotification())
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val pkgFilter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(
            this,
            packageReceiver,
            pkgFilter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        serviceScope.launch(Dispatchers.IO) {
            reconcileInstalledPackages()
        }
    }

    private fun reconcileInstalledPackages() {
        val packages = packageManager.getInstalledApplications(0)
        for (app in packages) {
            PackageEnforcementReceiver.enforcePackageIfUnauthorized(this, app.packageName)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_REPOST_ALERT -> {
                if (lastState != BatteryComplianceState.NORMAL) {
                    postAlarmNotification(lastState, lastLevel)
                }
            }
            ACTION_REEVALUATE -> {
                registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let {
                    handleBatteryIntent(it)
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(batteryReceiver)
        unregisterReceiver(packageReceiver)
        stopAlertLoop()
        serviceScope.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun handleBatteryIntent(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        if (level < 0) return

        val percent = (level * 100) / scale
        val store = DeviceProtectedStore(this)
        val enabled = store.getInt(KEY_ENFORCER_ENABLED, 1) == 1
        if (!enabled) {
            if (lastState != BatteryComplianceState.NORMAL) {
                lastState = BatteryComplianceState.NORMAL
                stopAlertLoop()
                sendBroadcast(Intent(ACTION_BATTERY_COMPLIANT).setPackage(packageName))
            }
            return
        }

        val low = store.getInt(KEY_LOW_THRESHOLD, BatteryStateEvaluator.DEFAULT_LOW_THRESHOLD)
        val high = store.getInt(KEY_HIGH_THRESHOLD, BatteryStateEvaluator.DEFAULT_HIGH_THRESHOLD)
        val newState = BatteryStateEvaluator.evaluate(percent, plugged != 0, low, high)
        lastLevel = percent

        if (newState == BatteryComplianceState.NORMAL) {
            if (lastState != BatteryComplianceState.NORMAL) {
                lastState = BatteryComplianceState.NORMAL
                stopAlertLoop()
                sendBroadcast(Intent(ACTION_BATTERY_COMPLIANT).setPackage(packageName))
                triggerWebhookIfConfigured(BatteryComplianceState.NORMAL, percent)
            }
        } else {
            val stateChanged = lastState != newState
            lastState = newState
            if (stateChanged) {
                startAlertLoop(newState, percent)
                triggerWebhookIfConfigured(newState, percent)
            } else {
                postAlarmNotification(newState, percent)
            }
        }
    }

    private fun startAlertLoop(state: BatteryComplianceState, level: Int) {
        nagJob?.cancel()
        val nagSeconds = DeviceProtectedStore(this).getInt(KEY_NAG_INTERVAL_SEC, 20).coerceIn(5, 120)
        nagJob = serviceScope.launch {
            while (isActive && lastState != BatteryComplianceState.NORMAL) {
                postAlarmNotification(lastState, lastLevel)
                playAlarmAndVibrate()
                launchAlertActivity(lastState, lastLevel)
                delay(nagSeconds * 1000L)
            }
        }
    }

    private fun stopAlertLoop() {
        nagJob?.cancel()
        nagJob = null
        currentRingtone?.stop()
        currentRingtone = null
        getSystemService(NotificationManager::class.java).cancel(ALERT_NOTIFICATION_ID)
    }

    private fun playAlarmAndVibrate() {
        val audioManager = getSystemService(AudioManager::class.java)
        val maxAlarm = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        if (audioManager.getStreamVolume(AudioManager.STREAM_ALARM) < maxAlarm / 2) {
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, (maxAlarm * 3) / 4, 0)
        }
        val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        currentRingtone?.stop()
        currentRingtone = RingtoneManager.getRingtone(this, alarmUri)?.apply {
            audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            play()
        }

        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(VIBRATOR_SERVICE) as Vibrator
        }
        vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 250, 500), -1))
    }

    private fun launchAlertActivity(state: BatteryComplianceState, level: Int) {
        val intent = Intent(this, BatteryAlertActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(BatteryAlertActivity.EXTRA_STATE, state.name)
            putExtra(BatteryAlertActivity.EXTRA_LEVEL, level)
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            // Full-screen notification intent covers background activity restrictions
        }
    }

    private fun postAlarmNotification(state: BatteryComplianceState, level: Int) {
        val fullScreenIntent = Intent(this, BatteryAlertActivity::class.java).apply {
            putExtra(BatteryAlertActivity.EXTRA_STATE, state.name)
            putExtra(BatteryAlertActivity.EXTRA_LEVEL, level)
        }
        val fullScreenPending = PendingIntent.getActivity(
            this,
            101,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val deletePending = PendingIntent.getBroadcast(
            this,
            102,
            Intent(this, AlertDismissedReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (state == BatteryComplianceState.MUST_UNPLUG) {
            "Unplug Charger ($level%)"
        } else {
            "Plug In Charger ($level%)"
        }

        val notification = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_lock_shield)
            .setContentTitle(title)
            .setContentText("Charger compliance required.")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(fullScreenPending, true)
            .setDeleteIntent(deletePending)
            .build()

        getSystemService(NotificationManager::class.java).notify(ALERT_NOTIFICATION_ID, notification)
    }

    private fun triggerWebhookIfConfigured(state: BatteryComplianceState, level: Int) {
        val urlStr = DeviceProtectedStore(this).getString(KEY_WEBHOOK_URL)?.trim().orEmpty()
        if (urlStr.isEmpty() || !isAllowedWebhookUrl(urlStr)) return
        serviceScope.launch(Dispatchers.IO) {
            try {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 5000
                    readTimeout = 5000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
                val payload = """{"state":"${state.name}","level":$level}"""
                conn.outputStream.use { it.write(payload.toByteArray()) }
                conn.responseCode
                conn.disconnect()
            } catch (_: Exception) {
                // Best-effort webhook
            }
        }
    }

    private fun isAllowedWebhookUrl(urlStr: String): Boolean {
        val url = try {
            URL(urlStr)
        } catch (_: Exception) {
            return false
        }
        val protocol = url.protocol.lowercase()
        if (protocol == "https") return true
        if (protocol != "http") return false
        val host = url.host.lowercase()
        if (host == "localhost" || host == "127.0.0.1" || host.endsWith(".local")) return true
        if (host.startsWith("10.") || host.startsWith("192.168.")) return true
        if (host.startsWith("172.")) {
            val secondOctet = host.removePrefix("172.").substringBefore('.').toIntOrNull()
            if (secondOctet != null && secondOctet in 16..31) return true
        }
        return false
    }

    private fun ensureChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(MONITOR_CHANNEL_ID, "Battery Monitor", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(ALERT_CHANNEL_ID, "Battery Compliance Alarm", NotificationManager.IMPORTANCE_HIGH).apply {
                setBypassDnd(true)
            }
        )
    }

    private fun buildMonitorNotification(): Notification =
        NotificationCompat.Builder(this, MONITOR_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_lock_shield)
            .setContentTitle("RemanLock Active")
            .setContentText("Monitoring battery compliance.")
            .setOngoing(true)
            .build()

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val NOTIFICATION_ID = 1001
        const val ALERT_NOTIFICATION_ID = 1002
        const val MONITOR_CHANNEL_ID = "reman_monitor"
        const val ALERT_CHANNEL_ID = "reman_battery_alarm"
        const val ACTION_REPOST_ALERT = "com.reman.lock.ACTION_REPOST_ALERT"
        const val ACTION_REEVALUATE = "com.reman.lock.ACTION_REEVALUATE"
        const val ACTION_BATTERY_COMPLIANT = "com.reman.lock.ACTION_BATTERY_COMPLIANT"
        const val KEY_ENFORCER_ENABLED = "battery_enforcer_enabled"
        const val KEY_LOW_THRESHOLD = "battery_low_threshold"
        const val KEY_HIGH_THRESHOLD = "battery_high_threshold"
        const val KEY_NAG_INTERVAL_SEC = "battery_nag_interval_sec"
        const val KEY_WEBHOOK_URL = "battery_webhook_url"
    }
}
