package com.reman.lock.security

import com.reman.lock.storage.KeyValueStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class PinManager(
    private val store: KeyValueStore,
    private val monotonicMillis: () -> Long,
    private val nowMillis: () -> Long
) {
    constructor(
        store: KeyValueStore,
        nowMillis: () -> Long = System::currentTimeMillis
    ) : this(
        store = store,
        monotonicMillis = { System.nanoTime() / 1_000_000L },
        nowMillis = nowMillis
    )

    private var inMemoryMonotonicUnlockAt: Long = 0L
    sealed interface VerifyResult {
        data object Success : VerifyResult
        data class Invalid(val failedAttempts: Int) : VerifyResult
        data class LockedOut(val remainingMillis: Long) : VerifyResult
    }

    fun isPinSet(): Boolean =
        !store.getString(KEY_HASH).isNullOrEmpty() && !store.getString(KEY_SALT).isNullOrEmpty()

    fun createPin(pin: String) {
        require(pin.length in MIN_PIN_LENGTH..MAX_PIN_LENGTH && pin.all { it.isDigit() }) {
            "PIN must be $MIN_PIN_LENGTH-$MAX_PIN_LENGTH digits"
        }
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val hash = pbkdf2(pin, salt)
        store.putString(KEY_SALT, Base64.getEncoder().encodeToString(salt))
        store.putString(KEY_HASH, Base64.getEncoder().encodeToString(hash))
        resetFailures()
    }

    fun getRemainingLockoutMillis(): Long {
        val monoRemaining = inMemoryMonotonicUnlockAt - monotonicMillis()
        val unlockAt = store.getLong(KEY_LOCKOUT_UNTIL, 0L)
        if (unlockAt <= 0L && monoRemaining <= 0L) return 0L
        val now = nowMillis()
        var wallRemaining = if (unlockAt > 0L) unlockAt - now else 0L
        if (wallRemaining > LONG_COOLDOWN_MS) {
            // Clamp if RTC jumped backward (e.g., drained Wi-Fi tablet battery)
            wallRemaining = LONG_COOLDOWN_MS
            store.putLong(KEY_LOCKOUT_UNTIL, now + LONG_COOLDOWN_MS)
        }
        val effective = maxOf(wallRemaining, monoRemaining)
        return if (effective > 0L) effective else 0L
    }

    fun verifyPin(pin: String): VerifyResult {
        val remaining = getRemainingLockoutMillis()
        if (remaining > 0L) {
            return VerifyResult.LockedOut(remaining)
        }
        val saltB64 = store.getString(KEY_SALT) ?: return VerifyResult.Invalid(0)
        val hashB64 = store.getString(KEY_HASH) ?: return VerifyResult.Invalid(0)
        val salt = runCatching { Base64.getDecoder().decode(saltB64) }.getOrNull()
            ?: return VerifyResult.Invalid(0)
        val expectedHash = runCatching { Base64.getDecoder().decode(hashB64) }.getOrNull()
            ?: return VerifyResult.Invalid(0)
        if (salt.isEmpty() || expectedHash.isEmpty()) return VerifyResult.Invalid(0)
        val actualHash = pbkdf2(pin, salt)

        return if (MessageDigest.isEqual(expectedHash, actualHash)) {
            resetFailures()
            VerifyResult.Success
        } else {
            val failures = store.getInt(KEY_FAILED_ATTEMPTS, 0) + 1
            store.putInt(KEY_FAILED_ATTEMPTS, failures)
            val cooldown = when {
                failures >= 8 -> LONG_COOLDOWN_MS
                failures >= 5 -> SHORT_COOLDOWN_MS
                else -> 0L
            }
            if (cooldown > 0L) {
                store.putLong(KEY_LOCKOUT_UNTIL, nowMillis() + cooldown)
                inMemoryMonotonicUnlockAt = monotonicMillis() + cooldown
                VerifyResult.LockedOut(cooldown)
            } else {
                VerifyResult.Invalid(failures)
            }
        }
    }

    fun changePin(currentPin: String, newPin: String): Boolean {
        if (verifyPin(currentPin) !is VerifyResult.Success) return false
        createPin(newPin)
        return true
    }

    private fun resetFailures() {
        store.putInt(KEY_FAILED_ATTEMPTS, 0)
        store.putLong(KEY_LOCKOUT_UNTIL, 0L)
        inMemoryMonotonicUnlockAt = 0L
    }

    private fun pbkdf2(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, KEY_LENGTH_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec)
                .encoded
        } finally {
            spec.clearPassword()
        }
    }

    companion object {
        private const val KEY_SALT = "pin_salt"
        private const val KEY_HASH = "pin_hash"
        private const val KEY_FAILED_ATTEMPTS = "pin_failed_attempts"
        private const val KEY_LOCKOUT_UNTIL = "pin_lockout_until"
        private const val ITERATIONS = 120_000
        private const val SALT_BYTES = 16
        private const val KEY_LENGTH_BITS = 256
        const val MIN_PIN_LENGTH = 4
        const val MAX_PIN_LENGTH = 12
        const val SHORT_COOLDOWN_MS = 30_000L
        const val LONG_COOLDOWN_MS = 300_000L
    }
}
