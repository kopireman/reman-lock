package com.reman.lock.policy

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BloatwareSafetyAllowlistTest {

    @Test
    fun corePackagesAndSelfAreProtected() {
        assertTrue(BloatwareSafetyAllowlist.isProtected("com.reman.lock"))
        assertTrue(BloatwareSafetyAllowlist.isProtected("android"))
        assertTrue(BloatwareSafetyAllowlist.isProtected("com.android.systemui"))
        assertTrue(BloatwareSafetyAllowlist.isProtected("com.android.settings"))
        assertTrue(BloatwareSafetyAllowlist.isProtected("com.android.providers.settings"))
        assertTrue(BloatwareSafetyAllowlist.isProtected("com.google.android.packageinstaller"))
        assertTrue(BloatwareSafetyAllowlist.isProtected("com.google.android.gms"))
        assertTrue(BloatwareSafetyAllowlist.isProtected("com.google.android.webview"))
        assertTrue(BloatwareSafetyAllowlist.isProtected("com.android.vending"))
        assertFalse(BloatwareSafetyAllowlist.isProtected("com.android.chrome"))
    }

    @Test
    fun defaultLauncherIsProtected() {
        assertTrue(
            BloatwareSafetyAllowlist.isProtected(
                packageName = "com.sec.android.app.launcher",
                defaultLauncherPackage = "com.sec.android.app.launcher"
            )
        )
        assertFalse(
            BloatwareSafetyAllowlist.isProtected(
                packageName = "com.example.bloatware",
                defaultLauncherPackage = "com.sec.android.app.launcher"
            )
        )
    }

    @Test
    fun persistentAppsEnabledImesAndCoreModulesAreProtected() {
        assertTrue(BloatwareSafetyAllowlist.isProtected("com.google.android.permissioncontroller"))
        assertTrue(BloatwareSafetyAllowlist.isProtected("com.android.networkstack"))
        assertTrue(BloatwareSafetyAllowlist.isProtected("com.android.bluetooth"))
        assertTrue(BloatwareSafetyAllowlist.isProtected("com.google.android.ext.services"))
        assertTrue(
            BloatwareSafetyAllowlist.isProtected(
                packageName = "com.google.android.inputmethod.latin",
                enabledImePackages = setOf("com.google.android.inputmethod.latin")
            )
        )
        assertTrue(
            BloatwareSafetyAllowlist.isProtected(
                packageName = "com.oem.persistent.service",
                isPersistent = true
            )
        )
    }
}
