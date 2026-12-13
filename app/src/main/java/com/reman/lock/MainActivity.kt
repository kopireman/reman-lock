package com.reman.lock

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.reman.lock.battery.BatteryMonitorService
import com.reman.lock.policy.PolicyController
import com.reman.lock.security.PinManager
import com.reman.lock.storage.DeviceProtectedStore
import com.reman.lock.ui.AdminDashboardScreen
import com.reman.lock.ui.PinLockScreen

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startForegroundService(Intent(this, BatteryMonitorService::class.java))

        val store = DeviceProtectedStore(this)
        val pinManager = PinManager(store)
        val policyController = PolicyController(this, store)
        policyController.ensureCoreHardening()
        policyController.syncTempUnhideExpiry()

        setContent {
            MaterialTheme {
                var isUnlocked by remember { mutableStateOf(false) }
                val lifecycleOwner = LocalLifecycleOwner.current

                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_STOP) {
                            isUnlocked = false
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                if (isUnlocked) {
                    AdminDashboardScreen(
                        policyController = policyController,
                        pinManager = pinManager,
                        store = store,
                        onLockNow = { isUnlocked = false }
                    )
                } else {
                    PinLockScreen(
                        pinManager = pinManager,
                        onUnlocked = { isUnlocked = true }
                    )
                }
            }
        }
    }
}
