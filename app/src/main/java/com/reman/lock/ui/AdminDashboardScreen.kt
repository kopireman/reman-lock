package com.reman.lock.ui

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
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
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.reman.lock.battery.BatteryMonitorService
import com.reman.lock.battery.BatteryStateEvaluator
import com.reman.lock.policy.BloatwareSafetyAllowlist
import com.reman.lock.policy.PolicyController
import com.reman.lock.security.PinManager
import com.reman.lock.storage.KeyValueStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class AppEntry(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val isPersistent: Boolean,
    val hasLauncherIcon: Boolean
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminDashboardScreen(
    policyController: PolicyController,
    pinManager: PinManager,
    store: KeyValueStore,
    onLockNow: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Status", "Installers", "Hide / Remove", "Battery")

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
                        text = { Text(title) }
                    )
                }
            }

            when (selectedTab) {
                0 -> StatusTab(policyController, pinManager)
                1 -> InstallersTab(policyController)
                2 -> AppsTab(policyController)
                3 -> BatteryTab(store)
            }
        }
    }
}

@Composable
private fun StatusTab(policyController: PolicyController, pinManager: PinManager) {
    var refreshTick by remember { mutableIntStateOf(0) }
    val isOwner = remember(refreshTick) { policyController.isDeviceOwner() }
    var factoryResetBlocked by remember(refreshTick) { mutableStateOf(policyController.isFactoryResetBlocked()) }
    var debuggingBlocked by remember(refreshTick) { mutableStateOf(policyController.isDebuggingBlocked()) }
    val auditEvents = remember(refreshTick) { policyController.getAuditEvents().take(10) }

    var showChangePinDialog by remember { mutableStateOf(false) }
    var showDecommissionDialog by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Device Owner Status", style = MaterialTheme.typography.titleMedium)
                        IconButton(onClick = { refreshTick++ }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                        }
                    }
                    Text(
                        text = if (isOwner) "ACTIVE (Device Owner)" else "INACTIVE (Not Device Owner)",
                        color = if (isOwner) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyLarge
                    )
                    if (!isOwner) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Run via USB ADB (on a tablet with no Google/OEM accounts):\nadb shell dpm set-device-owner com.reman.lock/.admin.RemanDeviceAdminReceiver",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Hardening Policies", style = MaterialTheme.typography.titleMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Block Factory Reset")
                            Text(
                                "Prevents wipe via Settings",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = factoryResetBlocked,
                            enabled = isOwner,
                            onCheckedChange = { checked ->
                                factoryResetBlocked = checked
                                policyController.setFactoryResetBlocked(checked)
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Block USB Debugging (ADB)")
                            Text(
                                "Disable for IT maintenance",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = debuggingBlocked,
                            enabled = isOwner,
                            onCheckedChange = { checked ->
                                debuggingBlocked = checked
                                policyController.setDebuggingBlocked(checked)
                            }
                        )
                    }
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { showChangePinDialog = true }) {
                    Text("Change Admin PIN")
                }
                if (isOwner) {
                    Button(
                        onClick = { showDecommissionDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("Release Device Owner")
                    }
                }
            }
        }

        if (statusMessage != null) {
            item {
                Text(statusMessage.orEmpty(), color = MaterialTheme.colorScheme.primary)
            }
        }

        if (auditEvents.isNotEmpty()) {
            item {
                Text("Recent Security Events", style = MaterialTheme.typography.titleMedium)
            }
            items(auditEvents) { event ->
                Text(
                    text = "• $event",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    if (showChangePinDialog) {
        var currentPin by remember { mutableStateOf("") }
        var newPin by remember { mutableStateOf("") }
        var activeField by remember { mutableIntStateOf(0) }
        var pinError by remember { mutableStateOf<String?>(null) }
        var isWorking by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { if (!isWorking) showChangePinDialog = false },
            title = { Text("Change Admin PIN") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PinDisplayBox(
                        label = "Current PIN",
                        length = currentPin.length,
                        isActive = activeField == 0,
                        onClick = { activeField = 0 }
                    )
                    PinDisplayBox(
                        label = "New PIN (4-12 digits)",
                        length = newPin.length,
                        isActive = activeField == 1,
                        onClick = { activeField = 1 }
                    )
                    if (pinError != null) {
                        Text(pinError.orEmpty(), color = MaterialTheme.colorScheme.error)
                    }
                    NumericPinPad(
                        enabled = !isWorking,
                        onDigit = { d ->
                            pinError = null
                            if (activeField == 0 && currentPin.length < PinManager.MAX_PIN_LENGTH) currentPin += d
                            else if (activeField == 1 && newPin.length < PinManager.MAX_PIN_LENGTH) newPin += d
                        },
                        onBackspace = {
                            if (activeField == 0 && currentPin.isNotEmpty()) currentPin = currentPin.dropLast(1)
                            else if (activeField == 1 && newPin.isNotEmpty()) newPin = newPin.dropLast(1)
                        },
                        onClear = {
                            if (activeField == 0) currentPin = "" else newPin = ""
                        }
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !isWorking,
                    onClick = {
                        if (newPin.length < PinManager.MIN_PIN_LENGTH) {
                            pinError = "New PIN must be at least ${PinManager.MIN_PIN_LENGTH} digits."
                            return@Button
                        }
                        isWorking = true
                        scope.launch {
                            val ok = withContext(Dispatchers.Default) {
                                pinManager.changePin(currentPin, newPin)
                            }
                            isWorking = false
                            if (ok) {
                                statusMessage = "Admin PIN updated."
                                showChangePinDialog = false
                            } else {
                                val rem = pinManager.getRemainingLockoutMillis()
                                pinError = if (rem > 0L) {
                                    "Locked out. Try again in ${(rem / 1000L) + 1}s."
                                } else {
                                    "Current PIN is incorrect."
                                }
                            }
                        }
                    }
                ) {
                    Text(if (isWorking) "Saving..." else "Save")
                }
            },
            dismissButton = {
                TextButton(enabled = !isWorking, onClick = { showChangePinDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showDecommissionDialog) {
        AlertDialog(
            onDismissRequest = { showDecommissionDialog = false },
            title = { Text("Release Device Owner?") },
            text = {
                Text("This unhides all hidden apps, clears all restrictions, and removes RemanLock as Device Owner.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        policyController.decommissionDeviceOwner()
                        showDecommissionDialog = false
                        refreshTick++
                        statusMessage = "Device Owner released."
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Release")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDecommissionDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun InstallersTab(policyController: PolicyController) {
    val context = LocalContext.current
    val isOwner = policyController.isDeviceOwner()
    var storesHidden by remember { mutableStateOf(policyController.areStoresHidden()) }
    var allowedInstallers by remember { mutableStateOf(policyController.getAllowedInstallerPackages()) }
    var searchQuery by remember { mutableStateOf("") }
    var refreshTick by remember { mutableIntStateOf(0) }

    val allApps = remember(refreshTick) { loadInstalledApps(context.packageManager) }
    val filteredApps = remember(searchQuery, allApps, allowedInstallers) {
        val q = searchQuery.trim().lowercase()
        allApps
            .filter {
                it.packageName != context.packageName &&
                    it.packageName != PolicyController.PLAY_STORE_PACKAGE &&
                    (it.hasLauncherIcon || !it.isSystem || it.packageName in allowedInstallers) &&
                    (q.isEmpty() || it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q))
            }
            .sortedWith(
                compareByDescending<AppEntry> { it.packageName in allowedInstallers }
                    .thenBy { it.isSystem }
                    .thenBy { it.label.lowercase() }
            )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Play Store & OEM Stores", style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Hide Play Store from employees")
                    Switch(
                        checked = storesHidden,
                        enabled = isOwner,
                        onCheckedChange = {
                            storesHidden = it
                            policyController.setStoresHidden(it)
                        }
                    )
                }
                OutlinedButton(
                    enabled = isOwner,
                    onClick = {
                        policyController.unhidePlayStoreTemporarily(15)
                        storesHidden = false
                    }
                ) {
                    Text("Unhide Play Store for 15 min")
                }
            }
        }

        Text("Allowed Installers", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            label = { Text("Search apps to allow/revoke") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(filteredApps, key = { it.packageName }) { app ->
                val isAllowed = app.packageName in allowedInstallers
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(app.label, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                app.packageName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = isAllowed,
                            enabled = isOwner,
                            onCheckedChange = { allow ->
                                policyController.setInstallerAllowed(app.packageName, allow)
                                allowedInstallers = policyController.getAllowedInstallerPackages()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppsTab(policyController: PolicyController) {
    val context = LocalContext.current
    val isOwner = policyController.isDeviceOwner()
    val defaultLauncher = remember { policyController.getDefaultLauncherPackage() }
    val enabledImes = remember { policyController.getEnabledImePackages() }
    var hiddenPackages by remember { mutableStateOf(policyController.getHiddenSystemPackages()) }
    var searchQuery by remember { mutableStateOf("") }
    var showSystemServices by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var actionResult by remember { mutableStateOf<String?>(null) }

    val allApps = remember(refreshTick) { loadInstalledApps(context.packageManager) }
    val filteredApps = remember(searchQuery, showSystemServices, allApps, hiddenPackages) {
        val q = searchQuery.trim().lowercase()
        allApps
            .filter { app ->
                val isHidden = app.packageName in hiddenPackages
                val isUserFacing = app.hasLauncherIcon || !app.isSystem || isHidden || app.packageName in PolicyController.STORE_PACKAGES
                val matchesScope = showSystemServices || isUserFacing
                val matchesQuery = q.isEmpty() ||
                    app.label.lowercase().contains(q) ||
                    app.packageName.lowercase().contains(q)
                matchesScope && matchesQuery
            }
            .sortedWith(
                compareByDescending<AppEntry> { it.packageName in hiddenPackages }
                    .thenBy { it.label.lowercase() }
            )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Hide / Remove Apps", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("System", style = MaterialTheme.typography.bodySmall)
                Switch(
                    checked = showSystemServices,
                    onCheckedChange = { showSystemServices = it }
                )
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            label = { Text("Search installed apps") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        if (actionResult != null) {
            Text(actionResult.orEmpty(), color = MaterialTheme.colorScheme.primary)
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(filteredApps, key = { it.packageName }) { app ->
                val isHidden = app.packageName in hiddenPackages
                val isProtected = BloatwareSafetyAllowlist.isProtected(
                    packageName = app.packageName,
                    defaultLauncherPackage = defaultLauncher,
                    enabledImePackages = enabledImes,
                    isPersistent = app.isPersistent
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(app.label, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "${app.packageName}${if (app.isSystem) " • System" else ""}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        when {
                            isHidden -> {
                                OutlinedButton(
                                    enabled = isOwner,
                                    onClick = {
                                        policyController.restoreHiddenApp(app.packageName)
                                        hiddenPackages = policyController.getHiddenSystemPackages()
                                        actionResult = "Restored ${app.label}"
                                    }
                                ) {
                                    Text("Unhide")
                                }
                            }
                            isProtected -> {
                                Text(
                                    "Protected",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            else -> {
                                OutlinedButton(
                                    enabled = isOwner,
                                    onClick = {
                                        val msg = policyController.removeOrHideApp(app.packageName)
                                        hiddenPackages = policyController.getHiddenSystemPackages()
                                        actionResult = "${app.label}: $msg"
                                        refreshTick++
                                    }
                                ) {
                                    Text(if (app.isSystem) "Hide" else "Uninstall")
                                }
                            }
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
    var lowThreshold by remember {
        mutableStateOf(store.getInt(BatteryMonitorService.KEY_LOW_THRESHOLD, BatteryStateEvaluator.DEFAULT_LOW_THRESHOLD).toString())
    }
    var highThreshold by remember {
        mutableStateOf(store.getInt(BatteryMonitorService.KEY_HIGH_THRESHOLD, BatteryStateEvaluator.DEFAULT_HIGH_THRESHOLD).toString())
    }
    var nagSeconds by remember {
        mutableStateOf(store.getInt(BatteryMonitorService.KEY_NAG_INTERVAL_SEC, 20).toString())
    }
    var webhookUrl by remember {
        mutableStateOf(store.getString(BatteryMonitorService.KEY_WEBHOOK_URL).orEmpty())
    }
    var savedMsg by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Battery Enforcer (Unstoppable)", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = lowThreshold,
            onValueChange = { if (it.all(Char::isDigit)) lowThreshold = it },
            label = { Text("Low Battery Alert (< %)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = highThreshold,
            onValueChange = { if (it.all(Char::isDigit)) highThreshold = it },
            label = { Text("High Battery Unplug Alert (>= %)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = nagSeconds,
            onValueChange = { if (it.all(Char::isDigit)) nagSeconds = it },
            label = { Text("Alarm Repeat Interval (seconds)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = webhookUrl,
            onValueChange = { webhookUrl = it },
            label = { Text("Smart-Plug Webhook URL (HTTPS or LAN HTTP)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Button(onClick = {
            val low = (lowThreshold.toIntOrNull() ?: BatteryStateEvaluator.DEFAULT_LOW_THRESHOLD).coerceIn(5, 80)
            val high = (highThreshold.toIntOrNull() ?: BatteryStateEvaluator.DEFAULT_HIGH_THRESHOLD).coerceIn(low + 5, 100)
            val nag = (nagSeconds.toIntOrNull() ?: 20).coerceIn(5, 120)
            store.putInt(BatteryMonitorService.KEY_LOW_THRESHOLD, low)
            store.putInt(BatteryMonitorService.KEY_HIGH_THRESHOLD, high)
            store.putInt(BatteryMonitorService.KEY_NAG_INTERVAL_SEC, nag)
            store.putString(BatteryMonitorService.KEY_WEBHOOK_URL, webhookUrl.trim())
            context.startForegroundService(
                Intent(context, BatteryMonitorService::class.java).apply {
                    action = BatteryMonitorService.ACTION_REEVALUATE
                }
            )
            savedMsg = "Battery settings saved & re-evaluated."
        }) {
            Text("Save Battery Settings")
        }
        if (savedMsg != null) {
            Text(savedMsg.orEmpty(), color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Suppress("DEPRECATION")
private fun loadInstalledApps(pm: PackageManager): List<AppEntry> {
    val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val launcherPackages = pm.queryIntentActivities(
        launcherIntent,
        PackageManager.MATCH_UNINSTALLED_PACKAGES or PackageManager.MATCH_DISABLED_COMPONENTS
    ).mapNotNull { it.activityInfo?.packageName }.toSet()

    return pm.getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES).map { info ->
        AppEntry(
            packageName = info.packageName,
            label = pm.getApplicationLabel(info).toString().ifBlank { info.packageName },
            isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
            isPersistent = (info.flags and ApplicationInfo.FLAG_PERSISTENT) != 0,
            hasLauncherIcon = info.packageName in launcherPackages
        )
    }
}
