# RemanLock verification harness (Author: Ihsan)
[CmdletBinding()]
param()

$ErrorActionPreference = "Stop"
$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
Set-Location $RepoRoot

$TmpDir = Join-Path $RepoRoot ".tmp"
if (-not (Test-Path $TmpDir)) {
    New-Item -ItemType Directory -Path $TmpDir -Force | Out-Null
}
$env:TEMP = $TmpDir
$env:TMP = $TmpDir

$Failures = New-Object System.Collections.Generic.List[string]
function Add-Failure([string]$Message) {
    $Failures.Add($Message)
    Write-Host "[FAIL] $Message" -ForegroundColor Red
}
function Write-Pass([string]$Message) {
    Write-Host "[PASS] $Message" -ForegroundColor Green
}

# 1. Python QR provisioning self-test (100% stdlib)
$QrTool = Join-Path $RepoRoot "tools\generate_provisioning_qr.py"
if (-not (Test-Path $QrTool)) {
    Add-Failure "Missing tools\generate_provisioning_qr.py"
} else {
    & python $QrTool --self-test
    if ($LASTEXITCODE -ne 0) {
        Add-Failure "generate_provisioning_qr.py --self-test exited with code $LASTEXITCODE"
    } else {
        Write-Pass "QR provisioning generator self-test"
    }
}

# 2. Git exclusion & .gitignore hygiene
$ExcludeFile = Join-Path $RepoRoot ".git\info\exclude"
$GitIgnoreFile = Join-Path $RepoRoot ".gitignore"
$PrivateNames = @(
    "AGENTS.md", "CLAUDE.md", "agent.md",
    ".claude/", ".cursor/", ".windsurf/", ".agents/",
    ".geminiignore", ".ignore", "plan/", "spikes/"
)

if (-not (Test-Path $ExcludeFile)) {
    Add-Failure "Missing .git\info\exclude"
} else {
    $ExcludeLines = Get-Content $ExcludeFile -Encoding UTF8 | ForEach-Object { $_.Trim() }
    foreach ($item in $PrivateNames) {
        if ($ExcludeLines -notcontains $item) {
            Add-Failure ".git\info\exclude is missing required private entry: $item"
        }
    }
}

if (-not (Test-Path $GitIgnoreFile)) {
    Add-Failure "Missing .gitignore"
} else {
    $GitIgnoreText = Get-Content $GitIgnoreFile -Raw -Encoding UTF8
    foreach ($item in $PrivateNames) {
        $escaped = [regex]::Escape($item.TrimEnd('/'))
        if ($GitIgnoreText -match "(?m)^\s*/?$escaped/?\s*$") {
            Add-Failure ".gitignore must NOT list private agent/plan path: $item"
        }
    }
}

$TrackedFiles = @(& git ls-files 2>$null)
foreach ($tracked in $TrackedFiles) {
    if ($tracked -match "^(AGENTS\.md|CLAUDE\.md|agent\.md|plan/|spikes/|\.claude/|\.cursor/|\.windsurf/|\.agents/)" -or
        $tracked -match "\.(jks|keystore)$") {
        Add-Failure "Forbidden private or keystore file is tracked by git: $tracked"
    }
}
if ($Failures.Count -eq 0) {
    Write-Pass "Git exclusion and .gitignore hygiene"
}

# 3. Secret & forbidden attribution scan across repository sources
$ForbiddenPatterns = @(
    ("Co-" + "Authored-By:"),
    ("Generated " + "with Claude"),
    ("Generated " + "by AI"),
    ("-----BEGIN " + "PRIVATE KEY-----"),
    ("-----BEGIN RSA " + "PRIVATE KEY-----")
)

$ScanRoots = @("tools", "scripts", "app", ".github", "README.md", "build.gradle.kts", "settings.gradle.kts", "gradle.properties")
foreach ($rel in $ScanRoots) {
    $target = Join-Path $RepoRoot $rel
    if (-not (Test-Path $target)) { continue }
    $files = if ((Get-Item $target).PSIsContainer) {
        Get-ChildItem -Path $target -Recurse -File | Where-Object {
            $_.FullName -notmatch "\\(build|\.gradle|\.tmp|\.venv|__pycache__)\\"
        }
    } else {
        @(Get-Item $target)
    }

    foreach ($file in $files) {
        if ($file.Extension -in @(".png", ".jpg", ".jar", ".apk", ".jks", ".keystore")) { continue }
        $text = Get-Content $file.FullName -Raw -Encoding UTF8
        if ($null -eq $text) { continue }
        foreach ($pat in $ForbiddenPatterns) {
            if ($text.IndexOf($pat, [System.StringComparison]::OrdinalIgnoreCase) -ge 0) {
                Add-Failure "Forbidden pattern '$pat' found in $($file.FullName)"
            }
        }
    }
}
Write-Pass "Zero-secret and authorship hygiene scan"

# 4. Static Android Manifest, XML, Pure-JVM Test & Compose Icon Guardrails (M2+)
$ManifestPath = Join-Path $RepoRoot "app\src\main\AndroidManifest.xml"
if (Test-Path $ManifestPath) {
    $ResRoot = Join-Path $RepoRoot "app\src\main\res"
    $XmlFiles = Get-ChildItem -Path (Join-Path $RepoRoot "app\src") -Filter "*.xml" -Recurse -File
    foreach ($xf in $XmlFiles) {
        try {
            [void][xml](Get-Content $xf.FullName -Raw -Encoding UTF8)
        } catch {
            Add-Failure "Invalid XML syntax in $($xf.FullName): $($_.Exception.Message)"
        }
    }

    $ManifestRaw = Get-Content $ManifestPath -Raw -Encoding UTF8
    if ($ManifestRaw -notmatch "FOREGROUND_SERVICE_SPECIAL_USE") {
        Add-Failure "AndroidManifest.xml missing FOREGROUND_SERVICE_SPECIAL_USE permission"
    }

    # Verify @drawable/<name> and @xml/<name> files exist
    foreach ($m in [regex]::Matches($ManifestRaw, '@(drawable|xml)/([A-Za-z0-9_]+)')) {
        $folder = $m.Groups[1].Value
        $name = $m.Groups[2].Value
        $expectedPath = Join-Path $ResRoot "$folder\$name.xml"
        if (-not (Test-Path $expectedPath)) {
            Add-Failure "AndroidManifest.xml references @$folder/$name, missing $expectedPath"
        }
    }

    # Verify @string/<name> entries exist in strings.xml
    $StringsPath = Join-Path $ResRoot "values\strings.xml"
    $StringsRaw = if (Test-Path $StringsPath) { Get-Content $StringsPath -Raw -Encoding UTF8 } else { "" }
    foreach ($m in [regex]::Matches($ManifestRaw, '@string/([A-Za-z0-9_]+)')) {
        $sName = $m.Groups[1].Value
        if ($StringsRaw -notmatch "name\s*=\s*`"$sName`"") {
            Add-Failure "AndroidManifest.xml references @string/$sName, missing in res\values\strings.xml"
        }
    }

    # Verify @style/<name> entries exist in themes.xml
    $ThemesPath = Join-Path $ResRoot "values\themes.xml"
    $ThemesRaw = if (Test-Path $ThemesPath) { Get-Content $ThemesPath -Raw -Encoding UTF8 } else { "" }
    foreach ($m in [regex]::Matches($ManifestRaw, '@style/([A-Za-z0-9_.]+)')) {
        $stName = [regex]::Escape($m.Groups[1].Value)
        if ($ThemesRaw -notmatch "name\s*=\s*`"$stName`"") {
            Add-Failure "AndroidManifest.xml references @style/$($m.Groups[1].Value), missing in res\values\themes.xml"
        }
    }

    # Verify manifest component classes once MainActivity.kt exists (M5+)
    $JavaRoot = Join-Path $RepoRoot "app\src\main\java\com\reman\lock"
    $MainActFile = Join-Path $JavaRoot "MainActivity.kt"
    $AllKtText = ""
    if (Test-Path $JavaRoot) {
        $AllKtFiles = Get-ChildItem -Path $JavaRoot -Filter "*.kt" -Recurse -File
        foreach ($kf in $AllKtFiles) {
            $AllKtText += "`n" + (Get-Content $kf.FullName -Raw -Encoding UTF8)
        }
    }
    foreach ($m in [regex]::Matches($ManifestRaw, 'android:name\s*=\s*"(\.[A-Za-z0-9_.]+|com\.reman\.lock\.[A-Za-z0-9_.]+)"')) {
        $clsRef = $m.Groups[1].Value
        $simpleName = ($clsRef -split '\.')[-1]
        if ($AllKtText -notmatch "\b(class|object)\s+$simpleName\b") {
            if (Test-Path $MainActFile) {
                Add-Failure "Manifest component '$clsRef' ($simpleName) not declared in Kotlin sources"
            } else {
                Write-Host "[INFO] Pending component class until M3-M5: $clsRef" -ForegroundColor DarkYellow
            }
        }
    }

    # Pure-JVM unit test import check (no android.* imports)
    $PureJvmFiles = @(
        "app\src\main\java\com\reman\lock\security\PinManager.kt",
        "app\src\main\java\com\reman\lock\battery\BatteryStateEvaluator.kt",
        "app\src\main\java\com\reman\lock\policy\BloatwareSafetyAllowlist.kt"
    )
    foreach ($relJvm in $PureJvmFiles) {
        $fullJvm = Join-Path $RepoRoot $relJvm
        if (Test-Path $fullJvm) {
            $jvmText = Get-Content $fullJvm -Raw -Encoding UTF8
            if ($jvmText -match "(?m)^\s*import\s+android\.") {
                Add-Failure "Pure-JVM tested file '$relJvm' must NOT import android.* packages"
            }
        }
    }

    # Allowed Compose Icons.Default.* check (plan.md §10.2)
    $AllowedIcons = @(
        "Lock", "Warning", "Check", "Close", "Delete", "Refresh",
        "Settings", "Info", "Add", "Search", "Clear", "Build",
        "Notifications", "KeyboardArrowRight", "ArrowBack"
    )
    if (Test-Path $JavaRoot) {
        foreach ($kf in (Get-ChildItem -Path $JavaRoot -Filter "*.kt" -Recurse -File)) {
            $ktContent = Get-Content $kf.FullName -Raw -Encoding UTF8
            foreach ($im in [regex]::Matches($ktContent, 'Icons\.(?:Default|AutoMirrored\.Filled|Filled)\.([A-Za-z0-9_]+)')) {
                $iconName = $im.Groups[1].Value
                if ($AllowedIcons -notcontains $iconName) {
                    Add-Failure "Disallowed/unverified Compose icon 'Icons...$iconName' in $($kf.Name). Use allowed list in plan.md §10.2."
                }
            }
        }
    }

    Write-Pass "Static Android manifest, XML, pure-JVM & Compose icon checks"
}

# 5. Optional Gradle unit test execution if local JDK + Android SDK exist
$AppGradle = Join-Path $RepoRoot "app\build.gradle.kts"
if ((Test-Path $AppGradle) -and $env:JAVA_HOME -and ($env:ANDROID_HOME -or $env:ANDROID_SDK_ROOT)) {
    $GradleCmd = Get-Command gradle -ErrorAction SilentlyContinue
    if ($GradleCmd) {
        Write-Host "[INFO] Running gradle testDebugUnitTest..." -ForegroundColor Cyan
        & gradle testDebugUnitTest
        if ($LASTEXITCODE -ne 0) {
            Add-Failure "gradle testDebugUnitTest failed with exit code $LASTEXITCODE"
        } else {
            Write-Pass "Gradle unit tests (testDebugUnitTest)"
        }
    }
}

if ($Failures.Count -gt 0) {
    Write-Host "`nVERIFICATION FAILED ($($Failures.Count) issue(s))." -ForegroundColor Red
    exit 1
}

Write-Host "`nALL VERIFICATION CHECKS PASSED." -ForegroundColor Green
exit 0
