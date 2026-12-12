package com.reman.lock.policy

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.reman.lock.storage.DeviceProtectedStore

class PackageEnforcementReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_PACKAGE_ADDED && action != Intent.ACTION_PACKAGE_REPLACED) {
            return
        }
        val pkg = intent.data?.schemeSpecificPart ?: return
        if (pkg == context.packageName) return

        val controller = PolicyController(context, DeviceProtectedStore(context))
        if (!controller.isDeviceOwner()) return

        val allowed = controller.getAllowedInstallerPackages()
        val installerPkg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val info = context.packageManager.getInstallSourceInfo(pkg)
                info.installingPackageName ?: info.initiatingPackageName ?: info.originatingPackageName
            } catch (_: Exception) {
                null
            }
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getInstallerPackageName(pkg)
        }

        val isAuthorized = installerPkg == null ||
            installerPkg == PolicyController.PLAY_STORE_PACKAGE ||
            installerPkg == context.packageName ||
            installerPkg in allowed

        if (!isAuthorized) {
            controller.recordAuditEvent("Blocked unauthorized install of $pkg by $installerPkg")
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
