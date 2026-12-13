package com.reman.lock.battery

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Bundle
import com.reman.lock.storage.DeviceProtectedStore
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

class BatteryAlertActivity : ComponentActivity() {

    private var alertStateName by mutableStateOf(BatteryComplianceState.MUST_CHARGE.name)
    private var alertLevel by mutableIntStateOf(0)

    private val complianceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == BatteryMonitorService.ACTION_BATTERY_COMPLIANT) {
                finish()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Intentionally blocked until charger compliance is met
            }
        })

        ContextCompat.registerReceiver(
            this,
            complianceReceiver,
            IntentFilter(BatteryMonitorService.ACTION_BATTERY_COMPLIANT),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        updateFromIntent(intent)

        setContent {
            val isMustUnplug = alertStateName == BatteryComplianceState.MUST_UNPLUG.name
            val level = alertLevel
            val bgColor = if (isMustUnplug) Color(0xFFB71C1C) else Color(0xFFE65100)
            val title = if (isMustUnplug) "UNPLUG CHARGER NOW" else "PLUG IN CHARGER NOW"
            val detail = if (isMustUnplug) {
                "Battery is at $level%. Unplug the charger immediately to protect battery health."
            } else {
                "Battery is at $level%. Connect the charger immediately to continue work."
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(bgColor)
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(96.dp)
                )
                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = detail,
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    textAlign = TextAlign.Center
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val batteryIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val level = batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = batteryIntent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val plugged = batteryIntent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        if (level < 0) return
        val percent = ((level * 100f) / scale).toInt().coerceIn(0, 100)
        val store = DeviceProtectedStore(this)
        val low = store.getInt(BatteryMonitorService.KEY_LOW_THRESHOLD, BatteryStateEvaluator.DEFAULT_LOW_THRESHOLD)
        val high = store.getInt(BatteryMonitorService.KEY_HIGH_THRESHOLD, BatteryStateEvaluator.DEFAULT_HIGH_THRESHOLD)
        if (BatteryStateEvaluator.evaluate(percent, plugged != 0, low, high) == BatteryComplianceState.NORMAL) {
            finish()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        updateFromIntent(intent)
    }

    private fun updateFromIntent(intent: Intent?) {
        alertStateName = intent?.getStringExtra(EXTRA_STATE) ?: BatteryComplianceState.MUST_CHARGE.name
        alertLevel = intent?.getIntExtra(EXTRA_LEVEL, 0) ?: 0
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(complianceReceiver)
    }

    companion object {
        const val EXTRA_STATE = "extra_battery_state"
        const val EXTRA_LEVEL = "extra_battery_level"
    }
}
