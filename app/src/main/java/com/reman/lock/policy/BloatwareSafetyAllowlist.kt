package com.reman.lock.policy

object BloatwareSafetyAllowlist {

    private val exactProtectedPackages = setOf(
        "com.reman.lock",
        "android",
        "com.android.systemui",
        "com.android.settings",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.gms",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.android.webview",
        "com.google.android.webview",
        "com.android.vending",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.ext.services",
        "com.google.android.ext.services",
        "com.android.networkstack",
        "com.google.android.networkstack",
        "com.android.bluetooth",
        "com.google.android.bluetooth"
    )

    private val protectedPrefixes = listOf(
        "com.android.providers."
    )

    fun isProtected(
        packageName: String,
        defaultLauncherPackage: String? = null,
        enabledImePackages: Set<String> = emptySet(),
        isPersistent: Boolean = false
    ): Boolean {
        if (packageName.isBlank()) return true
        if (isPersistent) return true
        if (packageName in exactProtectedPackages) return true
        if (packageName in enabledImePackages) return true
        if (protectedPrefixes.any { packageName.startsWith(it) }) return true
        if (!defaultLauncherPackage.isNullOrBlank() && packageName == defaultLauncherPackage) {
            return true
        }
        return false
    }
}
