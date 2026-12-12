package com.reman.lock.admin

import android.app.admin.DeviceAdminReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.reman.lock.policy.PolicyController
import com.reman.lock.storage.DeviceProtectedStore

class RemanDeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        val controller = PolicyController(context, DeviceProtectedStore(context))
        if (controller.isDeviceOwner()) {
            controller.applyInitialHardening()
        }
    }

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        super.onProfileProvisioningComplete(context, intent)
        val controller = PolicyController(context, DeviceProtectedStore(context))
        if (controller.isDeviceOwner()) {
            controller.applyInitialHardening()
        }
    }

    companion object {
        fun componentName(context: Context): ComponentName =
            ComponentName(context, RemanDeviceAdminReceiver::class.java)
    }
}
