package com.reman.lock.admin

import android.annotation.SuppressLint
import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.os.Bundle
import com.reman.lock.battery.BatteryMonitorService
import com.reman.lock.policy.PolicyController
import com.reman.lock.storage.DeviceProtectedStore

class ProvisioningModeActivity : Activity() {
    @SuppressLint("InlinedApi")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val result = Intent().apply {
            putExtra(
                DevicePolicyManager.EXTRA_PROVISIONING_MODE,
                DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE
            )
        }
        setResult(RESULT_OK, result)
        finish()
    }
}

class AdminPolicyComplianceActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val controller = PolicyController(this, DeviceProtectedStore(this))
        if (controller.isDeviceOwner()) {
            controller.applyInitialHardening()
        }
        startForegroundService(Intent(this, BatteryMonitorService::class.java))
        setResult(RESULT_OK)
        finish()
    }
}
