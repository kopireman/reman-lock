package com.reman.lock.security

import com.reman.lock.storage.InMemoryKeyValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinManagerTest {

    @Test
    fun createAndVerifyPinSuccess() {
        val store = InMemoryKeyValueStore()
        val manager = PinManager(store) { 1_000L }

        assertFalse(manager.isPinSet())
        manager.createPin("1234")
        assertTrue(manager.isPinSet())

        assertEquals(PinManager.VerifyResult.Success, manager.verifyPin("1234"))
    }

    @Test
    fun bruteForceCooldownEscalatesAtFiveAndEightFailures() {
        var now = 10_000L
        val store = InMemoryKeyValueStore()
        val manager = PinManager(store, monotonicMillis = { now }, nowMillis = { now })
        manager.createPin("2468")

        repeat(4) { idx ->
            val res = manager.verifyPin("0000")
            assertEquals(PinManager.VerifyResult.Invalid(idx + 1), res)
        }

        val fifth = manager.verifyPin("0000")
        assertEquals(PinManager.VerifyResult.LockedOut(30_000L), fifth)
        assertEquals(30_000L, manager.getRemainingLockoutMillis())

        now += 30_000L
        assertEquals(0L, manager.getRemainingLockoutMillis())
        assertEquals(PinManager.VerifyResult.LockedOut(30_000L), manager.verifyPin("0000"))

        now += 30_000L
        assertEquals(PinManager.VerifyResult.LockedOut(30_000L), manager.verifyPin("0000"))

        now += 30_000L
        val eighth = manager.verifyPin("0000")
        assertEquals(PinManager.VerifyResult.LockedOut(300_000L), eighth)

        now += 300_000L
        assertEquals(PinManager.VerifyResult.Success, manager.verifyPin("2468"))
        assertEquals(0L, manager.getRemainingLockoutMillis())
    }

    @Test
    fun changePinRequiresCurrentPin() {
        val store = InMemoryKeyValueStore()
        val manager = PinManager(store) { 1_000L }
        manager.createPin("1111")

        assertFalse(manager.changePin("9999", "2222"))
        assertTrue(manager.changePin("1111", "2222"))
        assertTrue(manager.verifyPin("1111") is PinManager.VerifyResult.Invalid)
        assertEquals(PinManager.VerifyResult.Success, manager.verifyPin("2222"))
    }

    @Test
    fun backwardRtcClockJumpIsClampedToLongCooldown() {
        var now = 1_700_000_000_000L
        var mono = 50_000L
        val store = InMemoryKeyValueStore()
        val manager = PinManager(store, monotonicMillis = { mono }, nowMillis = { now })
        manager.createPin("1234")

        repeat(5) { manager.verifyPin("0000") }
        assertEquals(30_000L, manager.getRemainingLockoutMillis())

        // Simulate reboot + RTC jumping backward by 2 years
        mono = 0L
        val rebootedManager = PinManager(store, monotonicMillis = { mono }, nowMillis = { now })
        now -= 63_072_000_000L
        val clamped = rebootedManager.getRemainingLockoutMillis()
        assertEquals(PinManager.LONG_COOLDOWN_MS, clamped)

        now += PinManager.LONG_COOLDOWN_MS
        mono += PinManager.LONG_COOLDOWN_MS
        assertEquals(0L, rebootedManager.getRemainingLockoutMillis())
    }

    @Test
    fun corruptedBase64InStoreDoesNotCrash() {
        val store = InMemoryKeyValueStore()
        store.putString("pin_salt", "!!!not-base64!!!")
        store.putString("pin_hash", "also-invalid")
        val manager = PinManager(store) { 1_000L }

        assertEquals(PinManager.VerifyResult.Invalid(0), manager.verifyPin("1234"))
    }
}
