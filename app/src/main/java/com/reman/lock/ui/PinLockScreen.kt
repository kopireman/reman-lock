package com.reman.lock.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.reman.lock.security.PinManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PinLockScreen(
    pinManager: PinManager,
    onUnlocked: () -> Unit
) {
    val isSetup = !pinManager.isPinSet()
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var activeField by remember { mutableIntStateOf(0) } // 0 = pin, 1 = confirmPin
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isVerifying by remember { mutableStateOf(false) }
    var lockoutRemainingMs by remember { mutableLongStateOf(pinManager.getRemainingLockoutMillis()) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(lockoutRemainingMs) {
        if (lockoutRemainingMs > 0L) {
            delay(1_000L)
            lockoutRemainingMs = pinManager.getRemainingLockoutMillis()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier.widthIn(max = 380.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = if (isSetup) "Create Admin PIN" else "RemanLock Admin",
                style = MaterialTheme.typography.headlineSmall
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (isSetup) {
                    "Set a 4-12 digit PIN to protect device policies."
                } else {
                    "Enter Admin PIN to access the console."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(16.dp))

            PinDisplayBox(
                label = if (isSetup) "New PIN" else "Admin PIN",
                length = pin.length,
                isActive = !isSetup || activeField == 0,
                onClick = { activeField = 0 }
            )

            if (isSetup) {
                Spacer(modifier = Modifier.height(10.dp))
                PinDisplayBox(
                    label = "Confirm PIN",
                    length = confirmPin.length,
                    isActive = activeField == 1,
                    onClick = { activeField = 1 }
                )
            }

            if (lockoutRemainingMs > 0L) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Locked out. Try again in ${(lockoutRemainingMs / 1000L) + 1}s.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
            } else if (errorMessage != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = errorMessage.orEmpty(),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            NumericPinPad(
                enabled = !isVerifying && lockoutRemainingMs <= 0L,
                onDigit = { digit ->
                    errorMessage = null
                    if (!isSetup || activeField == 0) {
                        if (pin.length < PinManager.MAX_PIN_LENGTH) pin += digit
                    } else {
                        if (confirmPin.length < PinManager.MAX_PIN_LENGTH) confirmPin += digit
                    }
                },
                onBackspace = {
                    if (!isSetup || activeField == 0) {
                        if (pin.isNotEmpty()) pin = pin.dropLast(1)
                    } else {
                        if (confirmPin.isNotEmpty()) confirmPin = confirmPin.dropLast(1)
                    }
                },
                onClear = {
                    if (!isSetup || activeField == 0) {
                        pin = ""
                    } else {
                        confirmPin = ""
                    }
                }
            )

            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = {
                    if (isSetup) {
                        when {
                            pin.length < PinManager.MIN_PIN_LENGTH ->
                                errorMessage = "PIN must be at least ${PinManager.MIN_PIN_LENGTH} digits."
                            activeField == 0 && confirmPin.isEmpty() -> {
                                activeField = 1
                                errorMessage = null
                            }
                            pin != confirmPin ->
                                errorMessage = "PINs do not match."
                            else -> {
                                isVerifying = true
                                scope.launch {
                                    withContext(Dispatchers.Default) {
                                        pinManager.createPin(pin)
                                    }
                                    isVerifying = false
                                    errorMessage = null
                                    onUnlocked()
                                }
                            }
                        }
                    } else {
                        isVerifying = true
                        scope.launch {
                            val result = withContext(Dispatchers.Default) {
                                pinManager.verifyPin(pin)
                            }
                            isVerifying = false
                            when (result) {
                                is PinManager.VerifyResult.Success -> {
                                    errorMessage = null
                                    onUnlocked()
                                }
                                is PinManager.VerifyResult.Invalid -> {
                                    errorMessage = "Incorrect PIN (attempt ${result.failedAttempts})."
                                    pin = ""
                                }
                                is PinManager.VerifyResult.LockedOut -> {
                                    lockoutRemainingMs = result.remainingMillis
                                    errorMessage = null
                                    pin = ""
                                }
                            }
                        }
                    }
                },
                enabled = !isVerifying && lockoutRemainingMs <= 0L && pin.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(
                    when {
                        isVerifying -> "Verifying..."
                        isSetup && activeField == 0 && confirmPin.isEmpty() -> "Next"
                        isSetup -> "Create PIN"
                        else -> "Unlock"
                    }
                )
            }
        }
    }
}

@Composable
internal fun PinDisplayBox(
    label: String,
    length: Int,
    isActive: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(
            width = if (isActive) 2.dp else 1.dp,
            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        ),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = if (length == 0) "Tap digits below" else "●".repeat(length),
                style = MaterialTheme.typography.titleMedium,
                color = if (length == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
internal fun NumericPinPad(
    enabled: Boolean,
    onDigit: (String) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit
) {
    val rows = listOf(
        listOf("1", "2", "3"),
        listOf("4", "5", "6"),
        listOf("7", "8", "9"),
        listOf("Clear", "0", "Del")
    )
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        rows.forEach { row ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                row.forEach { key ->
                    OutlinedButton(
                        onClick = {
                            when (key) {
                                "Clear" -> onClear()
                                "Del" -> onBackspace()
                                else -> onDigit(key)
                            }
                        },
                        enabled = enabled,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                    ) {
                        Text(
                            text = key,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = if (key.length == 1) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
        }
    }
}
