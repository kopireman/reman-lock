# RemanLock (`com.reman.lock`)

Enterprise Android Device Owner & Battery Compliance Console for company-owned tablets.

## Features
- **First-Start & Every-Open Admin PIN**: PBKDF2-HMAC-SHA256 (120k iterations) with brute-force cooldowns and automatic `ON_STOP` re-lock.
- **4-Layer Anti-Removal**: `setUninstallBlocked`, `setUserControlDisabledPackages` (Android 11+), `DISALLOW_SAFE_BOOT`, and toggleable `DISALLOW_FACTORY_RESET`.
- **Store Hiding & Allowed Installers**: Hides Google Play Store and OEM stores by default, supports 15-minute temporary maintenance unhide, built-in Device Owner silent APK installer, and `PackageEnforcementReceiver` to block unauthorized installs.
- **Bloatware Cleanup**: Uninstalls removable 3rd-party apps and hides system bloatware via `setApplicationHidden` with a safety allowlist and one-tap restore.
- **Unstoppable 40% / 90% Battery Enforcer**: Direct-Boot foreground service (`BatteryMonitorService`) that alerts with `USAGE_ALARM` audio, vibration, and a persistent full-screen warning until charger compliance is met.

---

## GitHub Actions Setup & Release Signing

Add these repository secrets in **Settings -> Secrets and variables -> Actions**:
- `SIGNING_KEYSTORE_BASE64`: Base64-encoded `.jks` keystore (`base64 -w0 release.jks`)
- `SIGNING_STORE_PASSWORD`: Keystore password
- `SIGNING_KEY_ALIAS`: Key alias
- `SIGNING_KEY_PASSWORD`: Key password

Trigger a release by pushing a tag (e.g., `git tag v1.0.0 && git push origin v1.0.0`) or running **Build and Release** via `workflow_dispatch`.

---

## Tablet Provisioning

### Option A: 6-Tap QR Setup (Fresh / Factory-Reset Tablets, No ADB)
1. Boot the factory-reset tablet to the **Welcome** screen.
2. Tap anywhere on the screen **6 times** to open the QR Provisioning scanner.
3. Connect to Wi-Fi and scan `provisioning-qr.png` from the GitHub Release.
4. Android downloads `remanlock-release.apk`, verifies its SHA-256 checksum, and sets RemanLock as **Device Owner**.
5. Open RemanLock and create your **Admin PIN**.

### Option B: One-Time USB ADB Setup (Existing Tablets, Keeps Data)
1. Remove any personal Google/OEM accounts from **Settings -> Accounts** temporarily.
2. Enable **USB Debugging** and connect the tablet to a PC.
3. Install `remanlock-release.apk` and run:
   ```bash
   adb install -r remanlock-release.apk
   adb shell dpm set-device-owner com.reman.lock/.admin.RemanDeviceAdminReceiver
   ```
4. Open RemanLock and create your **Admin PIN**.
