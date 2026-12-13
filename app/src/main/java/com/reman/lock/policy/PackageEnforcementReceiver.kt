package com.reman.lock.policy

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import com.reman.lock.storage.DeviceProtectedStore

class PackageEnforcementReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_PACKAGE_ADDED && action != Intent.ACTION_PACKAGE_REPLACED) {
            return
        }
        val pkg = intent.data?.schemeSpecificPart ?: return
        enforcePackageIfUnauthorized(context, pkg)
    }

    companion object {
        private val GENERIC_PACKAGE_INSTALLERS = setOf(
            "com.google.android.packageinstaller",
            "com.android.packageinstaller"
        )

        fun enforcePackageIfUnauthorized(context: Context, pkg: String) {
            if (pkg == context.packageName) return

            val controller = PolicyController(context, DeviceProtectedStore(context))
            if (!controller.isDeviceOwner()) return

            val appInfo = try {
                context.packageManager.getApplicationInfo(pkg, 0)
            } catch (_: Exception) {
                return
            }
            val isSystemApp = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0

            val allowed = controller.getAllowedInstallerPackages()
            val installerPkg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    val info = context.packageManager.getInstallSourceInfo(pkg)
                    info.initiatingPackageName ?: info.installingPackageName ?: info.originatingPackageName
                } catch (_: Exception) {
                    null
                }
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getInstallerPackageName(pkg)
            }

            val isAuthorized = when {
                installerPkg in GENERIC_PACKAGE_INSTALLERS -> false
                installerPkg == null -> isSystemApp || !controller.isDebuggingBlocked()
                else -> installerPkg == PolicyController.PLAY_STORE_PACKAGE ||
                    installerPkg == context.packageName ||
                    installerPkg in allowed
            }

            if (!isAuthorized) {
                controller.recordAuditEvent("Blocked unauthorized install of $pkg (initiator: ${installerPkg ?: "unknown"})")
                val statusIntent = Intent(context, PackageEnforcementReceiver::class.java).apply {
                    this.action = "com.reman.lock.ACTION_ENFORCE_UNINSTALL"
                }
                val pending = PendingIntent.getBroadcast(
                    context,
                    pkg.hashCode(),
                    statusIntent,
                    PolicyController.pendingMutableFlags()
                )
                context.packageManager.packageInstaller.uninstall(pkg, pending.intentSender)
            }
        }
    }
}
