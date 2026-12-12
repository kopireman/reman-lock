package com.reman.lock.ui

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.reman.lock.battery.BatteryMonitorService
import com.reman.lock.battery.BatteryStateEvaluator
import com.reman.lock.policy.BloatwareSafetyAllowlist
import com.reman.lock.policy.PolicyController
import com.reman.lock.security.PinManager
import com.reman.lock.storage.KeyValueStore

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminDashboardScreen(
    policyController: PolicyController,
    pinManager: PinManager,
    store: KeyValueStore,
    onLockNow: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Status", "Installers", "Bloatware", "Battery")

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("RemanLock Console") },
                actions = {
                    IconButton(onClick = onLockNow) {
                        Icon(Icons.Default.Lock, contentDescription = "Lock Console")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = { Text(title) },
                        icon = {
                            val icon = when (index) {
                                0 -> Icons.Default.Settings
                                1 -> Icons.Default.Build
                                2 -> Icons.Default.Delete
                                else -> Icons.Default.Notifications
                            }
                            Icon(icon, contentDescription = null)
                        }
                    )
                }
            }

            when (selectedTab) {
                0 -> StatusTab(policyController, pinManager)
                1 -> InstallersTab(policyController)
                2 -> BloatwareTab(policyController)
                3 -> BatteryTab(store)
            }
        }
    }
}

@Composable
private fun StatusTab(policyController: PolicyController, pinManager: PinManager) {
    val isOwner = remember { policyController.isDeviceOwner() }
    var factoryResetBlocked by remember { mutableStateOf(policyController.isFactoryResetBlocked()) }
    var showDecommissionDialog by remember { mutableStateOf(false) }
    var showChangePinDialog by remember { mutableStateOf(false) }
    var currentPinInput by remember { mutableStateOf("") }
    var newPinInput by remember { mutableStateOf("") }
    var statusNote by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = if (isOwner) "Device Owner: ACTIVE" else "Device Owner: NOT ACTIVE",
                    style = MaterialTheme.typography.titleMedium
                )
                if (!isOwner) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Run via USB ADB: adb shell dpm set-device-owner com.reman.lock/.admin.RemanDeviceAdminReceiver",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Block Factory Reset")
            Switch(
                checked = factoryResetBlocked,
                onCheckedChange = {
                    factoryResetBlocked = it
                    policyController.setFactoryResetBlocked(it)
                }
            )
        }

        OutlinedButton(onClick = {
            currentPinInput = ""
            newPinInput = ""
            showChangePinDialog = true
        }) {
            Text("Change Admin PIN")
        }

        if (isOwner) {
            OutlinedButton(
                onClick = { showDecommissionDialog = true },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) {
                Text("Decommission Device Owner")
            }
        }

        if (statusNote.isNotEmpty()) {
            Text(statusNote, style = MaterialTheme.typography.bodyMedium)
        }
    }

    if (showChangePinDialog) {
        AlertDialog(
            onDismissRequest = { showChangePinDialog = false },
            title = { Text("Change Admin PIN") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = currentPinInput,
                        onValueChange = { if (it.length <= PinManager.MAX_PIN_LENGTH && it.all(Char::isDigit)) currentPinInput = it },
                        label = { Text("Current PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = newPinInput,
                        onValueChange = { if (it.length <= PinManager.MAX_PIN_LENGTH && it.all(Char::isDigit)) newPinInput = it },
                        label = { Text("New PIN (4-12 digits)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newPinInput.length < PinManager.MIN_PIN_LENGTH) {
                        statusNote = "New PIN must be at least ${PinManager.MIN_PIN_LENGTH} digits."
                    } else if (pinManager.changePin(currentPinInput, newPinInput)) {
                        statusNote = "Admin PIN updated."
                        showChangePinDialog = false
                    } else {
                        statusNote = "Current PIN is incorrect."
                    }
                }) { Text("Update") }
            },
            dismissButton = {
                TextButton(onClick = { showChangePinDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showDecommissionDialog) {
        AlertDialog(
            onDismissRequest = { showDecommissionDialog = false },
            title = { Text("Release Device Owner?") },
            text = { Text("This removes all RemanLock enterprise restrictions and allows uninstallation.") },
            confirmButton = {
                TextButton(onClick = {
                    showDecommissionDialog = false
                    statusNote = if (policyController.decommissionDeviceOwner()) {
                        "Device Owner released."
                    } else {
                        "Failed to release Device Owner."
                    }
                }) { Text("Release") }
            },
            dismissButton = {
                TextButton(onClick = { showDecommissionDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun InstallersTab(policyController: PolicyController) {
    var storesHidden by remember { mutableStateOf(policyController.areStoresHidden()) }
    var allowedInstallers by remember { mutableStateOf(policyController.getAllowedInstallerPackages()) }
    var customPkg by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf("") }

    val apkPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            feedback = if (policyController.installApkSilently(uri)) {
                "Silent APK install started."
            } else {
                "Silent APK install failed (Device Owner required)."
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Hide Play Store & OEM Stores")
            Switch(
                checked = storesHidden,
                onCheckedChange = {
                    storesHidden = it
                    policyController.setStoresHidden(it)
                }
            )
        }

        Button(onClick = {
            policyController.unhidePlayStoreTemporarily(15)
            storesHidden = false
            feedback = "Play Store unhidden for 15 minutes."
        }) {
            Text("Unhide Play Store for 15 Minutes")
        }

        OutlinedButton(onClick = { apkPicker.launch(arrayOf("application/vnd.android.package-archive")) }) {
            Text("Install APK Silently (Device Owner)")
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = customPkg,
                onValueChange = { customPkg = it.trim() },
                label = { Text("Allowed Installer Package") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(onClick = {
                if (customPkg.isNotEmpty()) {
                    policyController.setInstallerAllowed(customPkg, true)
                    allowedInstallers = policyController.getAllowedInstallerPackages()
                    customPkg = ""
                }
            }) { Text("Allow") }
        }

        if (feedback.isNotEmpty()) {
            Text(feedback, style = MaterialTheme.typography.bodySmall)
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(allowedInstallers.toList()) { pkg ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(pkg, style = MaterialTheme.typography.bodyMedium)
                    IconButton(onClick = {
                        policyController.setInstallerAllowed(pkg, false)
                        allowedInstallers = policyController.getAllowedInstallerPackages()
                    }) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove")
                    }
                }
            }
        }
    }
}

@Composable
private fun BloatwareTab(policyController: PolicyController) {
    val context = LocalContext.current
    val pm = context.packageManager
    val defaultLauncher = remember { policyController.getDefaultLauncherPackage() }
    var search by remember { mutableStateOf("") }
    var statusMsg by remember { mutableStateOf("") }
    var hiddenPackages by remember { mutableStateOf(policyController.getHiddenSystemPackages()) }

    @Suppress("DEPRECATION")
    val apps = remember(search, hiddenPackages) {
        pm.getInstalledApplications(PackageManager.GET_META_DATA or PackageManager.MATCH_UNINSTALLED_PACKAGES)
            .filter { !BloatwareSafetyAllowlist.isProtected(it.packageName, defaultLauncher) }
            .filter {
                search.isBlank() ||
                    it.packageName.contains(search, ignoreCase = true) ||
                    pm.getApplicationLabel(it).toString().contains(search, ignoreCase = true)
            }
            .sortedWith(
                compareByDescending<ApplicationInfo> { it.packageName in hiddenPackages }
                    .thenBy { pm.getApplicationLabel(it).toString() }
            )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            label = { Text("Filter packages") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        if (statusMsg.isNotEmpty()) {
            Text(statusMsg, style = MaterialTheme.typography.bodySmall)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(apps, key = { it.packageName }) { app ->
                val isSystem = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                val isHidden = app.packageName in hiddenPackages
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(pm.getApplicationLabel(app).toString(), style = MaterialTheme.typography.bodyMedium)
                        Text(app.packageName, style = MaterialTheme.typography.bodySmall)
                    }
                    if (isHidden) {
                        IconButton(onClick = {
                            policyController.restoreHiddenApp(app.packageName)
                            hiddenPackages = policyController.getHiddenSystemPackages()
                            statusMsg = "Restored ${app.packageName}"
                        }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Restore")
                        }
                    } else {
                        TextButton(onClick = {
                            statusMsg = policyController.removeOrHideApp(app.packageName)
                            hiddenPackages = policyController.getHiddenSystemPackages()
                        }) {
                            Text(if (isSystem) "Hide" else "Uninstall")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BatteryTab(store: KeyValueStore) {
    val context = LocalContext.current
    var enabled by remember {
        mutableStateOf(store.getInt(BatteryMonitorService.KEY_ENFORCER_ENABLED, 1) == 1)
    }
    var lowThreshold by remember {
        mutableStateOf(
            store.getInt(BatteryMonitorService.KEY_LOW_THRESHOLD, BatteryStateEvaluator.DEFAULT_LOW_THRESHOLD).toString()
        )
    }
    var highThreshold by remember {
        mutableStateOf(
            store.getInt(BatteryMonitorService.KEY_HIGH_THRESHOLD, BatteryStateEvaluator.DEFAULT_HIGH_THRESHOLD).toString()
        )
    }
    var webhookUrl by remember {
        mutableStateOf(store.getString(BatteryMonitorService.KEY_WEBHOOK_URL).orEmpty())
    }
    var savedNote by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Enable 40% / 90% Battery Enforcer")
            Switch(
                checked = enabled,
                onCheckedChange = {
                    enabled = it
                    store.putInt(BatteryMonitorService.KEY_ENFORCER_ENABLED, if (it) 1 else 0)
                    context.startForegroundService(
                        Intent(context, BatteryMonitorService::class.java).apply {
                            action = BatteryMonitorService.ACTION_REEVALUATE
                        }
                    )
                }
            )
        }

        OutlinedTextField(
            value = lowThreshold,
            onValueChange = { if (it.all(Char::isDigit)) lowThreshold = it },
            label = { Text("Low Threshold (%)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = highThreshold,
            onValueChange = { if (it.all(Char::isDigit)) highThreshold = it },
            label = { Text("High Threshold (%)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = webhookUrl,
            onValueChange = { webhookUrl = it },
            label = { Text("Optional Smart-Plug Webhook URL") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Button(onClick = {
            val low = lowThreshold.toIntOrNull()?.coerceIn(10, 80) ?: BatteryStateEvaluator.DEFAULT_LOW_THRESHOLD
            val high = highThreshold.toIntOrNull()?.coerceIn(low + 5, 100) ?: BatteryStateEvaluator.DEFAULT_HIGH_THRESHOLD
            store.putInt(BatteryMonitorService.KEY_LOW_THRESHOLD, low)
            store.putInt(BatteryMonitorService.KEY_HIGH_THRESHOLD, high)
            store.putString(BatteryMonitorService.KEY_WEBHOOK_URL, webhookUrl.trim())
            context.startForegroundService(
                Intent(context, BatteryMonitorService::class.java).apply {
                    action = BatteryMonitorService.ACTION_REEVALUATE
                }
            )
            savedNote = "Battery settings saved ($low% - $high%)."
        }) {
            Text("Save Battery Policy")
        }
        if (savedNote.isNotEmpty()) {
            Text(savedNote, style = MaterialTheme.typography.bodySmall)
        }
    }
}
