package com.reman.lock.battery

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.reman.lock.policy.PolicyController
import com.reman.lock.storage.DeviceProtectedStore

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            val controller = PolicyController(context, DeviceProtectedStore(context))
            controller.ensureCoreHardening()
            controller.syncTempUnhideExpiry()
            val serviceIntent = Intent(context, BatteryMonitorService::class.java)
            context.startForegroundService(serviceIntent)
        }
    }
}
