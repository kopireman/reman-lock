package com.reman.lock.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.reman.lock.security.PinManager
import kotlinx.coroutines.delay

@Composable
fun PinLockScreen(
    pinManager: PinManager,
    onUnlocked: () -> Unit
) {
    val isSetup = !pinManager.isPinSet()
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var lockoutRemainingMs by remember { mutableLongStateOf(pinManager.getRemainingLockoutMillis()) }

    LaunchedEffect(lockoutRemainingMs) {
        if (lockoutRemainingMs > 0L) {
            delay(1_000L)
            lockoutRemainingMs = pinManager.getRemainingLockoutMillis()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier.widthIn(max = 400.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                modifier = Modifier.size(56.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = if (isSetup) "Create Admin PIN" else "RemanLock Admin",
                style = MaterialTheme.typography.headlineSmall
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (isSetup) {
                    "Set a 4-12 digit PIN to protect device policies."
                } else {
                    "Enter Admin PIN to access the console."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(24.dp))

            OutlinedTextField(
                value = pin,
                onValueChange = { if (it.length <= PinManager.MAX_PIN_LENGTH && it.all(Char::isDigit)) pin = it },
                label = { Text(if (isSetup) "New PIN" else "Admin PIN") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (isSetup) {
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = {
                        if (it.length <= PinManager.MAX_PIN_LENGTH && it.all(Char::isDigit)) confirmPin = it
                    },
                    label = { Text("Confirm PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (lockoutRemainingMs > 0L) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Locked out. Try again in ${(lockoutRemainingMs / 1000L) + 1}s.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
            } else if (errorMessage != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = errorMessage.orEmpty(),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = {
                    if (isSetup) {
                        when {
                            pin.length < PinManager.MIN_PIN_LENGTH ->
                                errorMessage = "PIN must be at least ${PinManager.MIN_PIN_LENGTH} digits."
                            pin != confirmPin ->
                                errorMessage = "PINs do not match."
                            else -> {
                                pinManager.createPin(pin)
                                errorMessage = null
                                onUnlocked()
                            }
                        }
                    } else {
                        when (val result = pinManager.verifyPin(pin)) {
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
                },
                enabled = lockoutRemainingMs <= 0L,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (isSetup) "Save PIN & Continue" else "Unlock")
            }
        }
    }
}
