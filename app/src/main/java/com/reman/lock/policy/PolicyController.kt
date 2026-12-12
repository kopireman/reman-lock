package com.reman.lock.policy

import android.Manifest
import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.UserManager
import com.reman.lock.admin.RemanDeviceAdminReceiver
import com.reman.lock.storage.KeyValueStore

class PolicyController(
    private val context: Context,
    private val store: KeyValueStore
) {
    private val dpm: DevicePolicyManager =
        context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    private val admin: ComponentName = RemanDeviceAdminReceiver.componentName(context)
    private val pm: PackageManager = context.packageManager

    fun isDeviceOwner(): Boolean = dpm.isDeviceOwnerApp(context.packageName)

    fun applyInitialHardening() {
        if (!isDeviceOwner()) return
        dpm.setUninstallBlocked(admin, context.packageName, true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            dpm.setUserControlDisabledPackages(admin, listOf(context.packageName))
        }
        dpm.addUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT)
        setFactoryResetBlocked(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            dpm.setPermissionGrantState(
                admin,
                context.packageName,
                Manifest.permission.POST_NOTIFICATIONS,
                DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED
            )
        }
        setStoresHidden(true)
        syncInstallRestrictions()
    }

    fun syncTempUnhideExpiry() {
        val storedUntil = store.getLong(KEY_TEMP_UNHIDE_UNTIL, 0L)
        if (storedUntil > 0L && System.currentTimeMillis() >= storedUntil) {
            setStoresHidden(true)
        }
    }

    fun isFactoryResetBlocked(): Boolean =
        store.getInt(KEY_FACTORY_RESET_BLOCKED, 1) == 1

    fun setFactoryResetBlocked(blocked: Boolean) {
        store.putInt(KEY_FACTORY_RESET_BLOCKED, if (blocked) 1 else 0)
        if (!isDeviceOwner()) return
        if (blocked) {
            dpm.addUserRestriction(admin, UserManager.DISALLOW_FACTORY_RESET)
        } else {
            dpm.clearUserRestriction(admin, UserManager.DISALLOW_FACTORY_RESET)
        }
    }

    fun areStoresHidden(): Boolean = store.getInt(KEY_STORES_HIDDEN, 1) == 1

    fun setStoresHidden(hidden: Boolean) {
        store.putInt(KEY_STORES_HIDDEN, if (hidden) 1 else 0)
        if (!hidden) {
            store.putLong(KEY_TEMP_UNHIDE_UNTIL, 0L)
        }
        if (!isDeviceOwner()) return
        for (pkg in STORE_PACKAGES) {
            if (isPackageInstalled(pkg)) {
                dpm.setApplicationHidden(admin, pkg, hidden)
            }
        }
    }

    fun unhidePlayStoreTemporarily(minutes: Int = 15) {
        setStoresHidden(false)
        val until = System.currentTimeMillis() + minutes * 60_000L
        store.putLong(KEY_TEMP_UNHIDE_UNTIL, until)
        Handler(Looper.getMainLooper()).postDelayed({
            val storedUntil = store.getLong(KEY_TEMP_UNHIDE_UNTIL, 0L)
            if (storedUntil > 0L && System.currentTimeMillis() >= storedUntil) {
                setStoresHidden(true)
            }
        }, minutes * 60_000L)
    }

    fun getTempUnhideRemainingMillis(): Long {
        val until = store.getLong(KEY_TEMP_UNHIDE_UNTIL, 0L)
        val rem = until - System.currentTimeMillis()
        return if (rem > 0L) rem else 0L
    }

    fun getAllowedInstallerPackages(): Set<String> =
        store.getStringSet(KEY_ALLOWED_INSTALLERS, emptySet())

    fun setInstallerAllowed(packageName: String, allowed: Boolean) {
        val updated = getAllowedInstallerPackages().toMutableSet()
        if (allowed) updated.add(packageName) else updated.remove(packageName)
        store.putStringSet(KEY_ALLOWED_INSTALLERS, updated)
        syncInstallRestrictions()
    }

    fun syncInstallRestrictions() {
        if (!isDeviceOwner()) return
        val extraInstallers = getAllowedInstallerPackages()
        if (extraInstallers.isEmpty()) {
            dpm.addUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY)
            dpm.addUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
        } else {
            dpm.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY)
            dpm.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
        }
    }

    fun installApkSilently(apkUri: Uri): Boolean {
        if (!isDeviceOwner()) return false
        val installer = pm.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            context.contentResolver.openInputStream(apkUri)?.use { input ->
                session.openWrite("reman_install", 0, -1).use { output ->
                    input.copyTo(output)
                    session.fsync(output)
                }
            } ?: return false
            val intent = Intent(context, PackageEnforcementReceiver::class.java).apply {
                action = ACTION_INSTALL_STATUS
            }
            val pending = PendingIntent.getBroadcast(
                context,
                sessionId,
                intent,
                pendingMutableFlags()
            )
            session.commit(pending.intentSender)
        }
        return true
    }

    fun getDefaultLauncherPackage(): String? {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    }

    fun removeOrHideApp(packageName: String): String {
        if (BloatwareSafetyAllowlist.isProtected(packageName, getDefaultLauncherPackage())) {
            return "Protected system package"
        }
        val info = try {
            @Suppress("DEPRECATION")
            pm.getApplicationInfo(packageName, PackageManager.MATCH_UNINSTALLED_PACKAGES)
        } catch (_: PackageManager.NameNotFoundException) {
            return "Package not found"
        }
        val isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        return if (!isSystem) {
            val intent = Intent(context, PackageEnforcementReceiver::class.java).apply {
                action = ACTION_UNINSTALL_STATUS
            }
            val pending = PendingIntent.getBroadcast(
                context,
                packageName.hashCode(),
                intent,
                pendingMutableFlags()
            )
            pm.packageInstaller.uninstall(packageName, pending.intentSender)
            "Uninstall requested"
        } else {
            if (!isDeviceOwner()) return "Device Owner required"
            dpm.setApplicationHidden(admin, packageName, true)
            val hidden = getHiddenSystemPackages().toMutableSet()
            hidden.add(packageName)
            store.putStringSet(KEY_HIDDEN_SYSTEM_PACKAGES, hidden)
            "System app hidden"
        }
    }

    fun restoreHiddenApp(packageName: String): Boolean {
        if (!isDeviceOwner()) return false
        val ok = dpm.setApplicationHidden(admin, packageName, false)
        val hidden = getHiddenSystemPackages().toMutableSet()
        hidden.remove(packageName)
        store.putStringSet(KEY_HIDDEN_SYSTEM_PACKAGES, hidden)
        return ok
    }

    fun getHiddenSystemPackages(): Set<String> =
        store.getStringSet(KEY_HIDDEN_SYSTEM_PACKAGES, emptySet())

    fun recordAuditEvent(message: String) {
        val existing = store.getStringSet(KEY_AUDIT_EVENTS, emptySet()).toMutableSet()
        existing.add("${System.currentTimeMillis()}: $message")
        store.putStringSet(KEY_AUDIT_EVENTS, existing)
    }

    @Suppress("DEPRECATION")
    fun decommissionDeviceOwner(): Boolean {
        if (!isDeviceOwner()) return false
        setStoresHidden(false)
        dpm.clearUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT)
        dpm.clearUserRestriction(admin, UserManager.DISALLOW_FACTORY_RESET)
        dpm.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY)
        dpm.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            dpm.setUserControlDisabledPackages(admin, emptyList())
        }
        dpm.setUninstallBlocked(admin, context.packageName, false)
        dpm.clearDeviceOwnerApp(context.packageName)
        return true
    }

    @Suppress("DEPRECATION")
    private fun isPackageInstalled(packageName: String): Boolean =
        try {
            pm.getPackageInfo(packageName, PackageManager.MATCH_UNINSTALLED_PACKAGES)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }

    companion object {
        fun pendingMutableFlags(): Int =
            PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        const val PLAY_STORE_PACKAGE = "com.android.vending"
        val STORE_PACKAGES = listOf(
            PLAY_STORE_PACKAGE,
            "com.sec.android.app.samsungapps",
            "com.xiaomi.mipicks",
            "com.huawei.appmarket",
            "com.amazon.venezia",
            "com.oppo.market",
            "com.vivo.appstore"
        )
        private const val KEY_FACTORY_RESET_BLOCKED = "policy_factory_reset_blocked"
        private const val KEY_STORES_HIDDEN = "policy_stores_hidden"
        private const val KEY_TEMP_UNHIDE_UNTIL = "policy_temp_unhide_until"
        private const val KEY_ALLOWED_INSTALLERS = "policy_allowed_installers"
        private const val KEY_HIDDEN_SYSTEM_PACKAGES = "policy_hidden_system_packages"
        private const val KEY_AUDIT_EVENTS = "policy_audit_events"
        private const val ACTION_INSTALL_STATUS = "com.reman.lock.ACTION_INSTALL_STATUS"
        private const val ACTION_UNINSTALL_STATUS = "com.reman.lock.ACTION_UNINSTALL_STATUS"
    }
}
