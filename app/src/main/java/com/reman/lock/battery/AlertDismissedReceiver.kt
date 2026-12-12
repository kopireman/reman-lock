package com.reman.lock.battery

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AlertDismissedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val serviceIntent = Intent(context, BatteryMonitorService::class.java).apply {
            action = BatteryMonitorService.ACTION_REPOST_ALERT
        }
        context.startForegroundService(serviceIntent)
    }
}
