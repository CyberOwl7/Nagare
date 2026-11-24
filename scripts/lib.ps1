# Shared helpers for the PowerShell build scripts. Dot-sourced, not run.
# Works with Windows PowerShell 5.1 and PowerShell 7. Run the scripts through the .cmd launchers next to them
# (double-click, or call from cmd/PowerShell); those bypass the execution policy for that run only.
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'  # Windows PowerShell's progress bar makes Invoke-WebRequest very slow
try { [Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12 } catch { }
$Root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
Set-Location $Root

function Die([string]$msg) { $Host.UI.WriteErrorLine("error: $msg"); exit 1 }

# Runs a native program and stops the script if it fails. Native programs often write progress and warnings to
# stderr; Windows PowerShell turns that into errors that 'Stop' would make fatal, so it's relaxed here and only
# the exit code counts. Output is passed through, so the result can also be captured.
function Invoke-Native {
    $exe = $args[0]
    $rest = @($args | Select-Object -Skip 1)
    $ErrorActionPreference = 'Continue'
    & $exe @rest
    if ($LASTEXITCODE -ne 0) { Die "$(Split-Path -Leaf $exe) failed (exit code $LASTEXITCODE)" }
}

# Like Invoke-Native, but returns $true/$false instead of stopping, and discards all output.
function Test-Native {
    $exe = $args[0]
    $rest = @($args | Select-Object -Skip 1)
    $ErrorActionPreference = 'Continue'
    & $exe @rest *> $null
    return $LASTEXITCODE -eq 0
}

# Finds a JDK the way gradlew.bat does (JAVA_HOME, then PATH), falling back to the one bundled with Android
# Studio. Sets JAVA_HOME for this run when it had to look further than PATH, so Gradle and sdkmanager use it too.
function Require-Java {
    $java = $null
    if ($env:JAVA_HOME) {
        $java = Join-Path $env:JAVA_HOME 'bin\java.exe'
        if (-not (Test-Path $java)) { Die "JAVA_HOME is set to '$env:JAVA_HOME', but there is no bin\java.exe in it. Fix or unset JAVA_HOME." }
    } elseif (Get-Command java -ErrorAction SilentlyContinue) {
        $java = (Get-Command java).Source
    } else {
        foreach ($jbr in "$env:ProgramFiles\Android\Android Studio\jbr", "$env:LOCALAPPDATA\Programs\Android Studio\jbr") {
            if (Test-Path "$jbr\bin\java.exe") { $env:JAVA_HOME = $jbr; $java = "$jbr\bin\java.exe"; break }
        }
    }
    if (-not $java) { Die 'Java 17+ is required: install a JDK (e.g. Temurin 21) and put it on PATH or set JAVA_HOME.' }
    $ErrorActionPreference = 'Continue'
    $line = & $java -version 2>&1 | ForEach-Object { "$_" } | Select-Object -First 1
    if ($line -match 'version "(\d+)' -and [int]$Matches[1] -lt 17) { Die "Java 17+ is required, found: $line ($java)" }
}

# Reads a value from a Java .properties file such as local.properties (undoing \\, \: and \uXXXX escapes).
function Get-Property([string]$file, [string]$key) {
    if (-not (Test-Path -LiteralPath $file)) { return $null }
    $m = Select-String -LiteralPath $file -Pattern ('^\s*' + [regex]::Escape($key) + '\s*[=:]\s*(.*)$') | Select-Object -First 1
    if (-not $m) { return $null }
    $unescape = [Text.RegularExpressions.MatchEvaluator] {
        param($x)
        $g = $x.Groups[1].Value
        if ($g.Length -eq 5) { [string][char][Convert]::ToInt32($g.Substring(1), 16) } else { $g }
    }
    return [regex]::Replace($m.Matches[0].Groups[1].Value.TrimEnd(), '\\(u[0-9a-fA-F]{4}|.)', $unescape)
}

# Escapes a value for a .properties file, the way Android Studio writes sdk.dir (C\:\\Users\\...).
function ConvertTo-PropertyValue([string]$value) {
    $sb = New-Object Text.StringBuilder
    foreach ($c in $value.ToCharArray()) {
        if ($c -eq [char]'\' -or $c -eq [char]':' -or $c -eq [char]'=') { [void]$sb.Append('\').Append($c) }
        elseif ([int]$c -gt 126) { [void]$sb.Append(('\u{0:x4}' -f [int]$c)) }
        else { [void]$sb.Append($c) }
    }
    return $sb.ToString()
}

function Get-SdkDir {
    if ($env:ANDROID_HOME) { return $env:ANDROID_HOME }
    if ($env:ANDROID_SDK_ROOT) { return $env:ANDROID_SDK_ROOT }
    return Get-Property (Join-Path $Root 'local.properties') 'sdk.dir'
}

function Require-Sdk {
    $sdk = Get-SdkDir
    if (-not $sdk) { Die 'Android SDK not found. Run scripts\setup-sdk.cmd, or set ANDROID_HOME.' }
    if (-not (Test-Path $sdk)) { Die "Android SDK not found at $sdk. Run scripts\setup-sdk.cmd, or fix ANDROID_HOME / sdk.dir in local.properties." }
}

function Get-Adb {
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    $sdk = Get-SdkDir
    if ($sdk -and (Test-Path "$sdk\platform-tools\adb.exe")) { return "$sdk\platform-tools\adb.exe" }
    Die 'adb not found. Run scripts\setup-sdk.cmd.'
}

function Require-Device {
    $adb = Get-Adb
    $devices = Invoke-Native $adb devices | Select-Object -Skip 1 | Where-Object { $_ -match "`tdevice$" }
    if (-not $devices) { Die "No device or emulator connected (check 'adb devices', enable USB debugging)." }
}

function Get-DeviceAbi { return "$(Invoke-Native (Get-Adb) shell getprop ro.product.cpu.abi)".Trim() }

function Invoke-Gradle {
    $gradlew = Join-Path $Root 'gradlew.bat'
    if (-not (Test-Path $gradlew)) { Die "gradlew.bat not found in $Root" }
    Invoke-Native $gradlew --console=plain @args
}

# The APK for the device's ABI, falling back to the universal one.
function Get-DeviceApk([string]$variant) {
    $abi = Get-DeviceAbi
    $apk = Get-ChildItem "app\build\outputs\apk\$variant\app-$abi-$variant*.apk" -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $apk) { $apk = Get-ChildItem "app\build\outputs\apk\$variant\app-universal-$variant*.apk" -ErrorAction SilentlyContinue | Select-Object -First 1 }
    if (-not $apk) { Die "No $variant APK in app\build\outputs\apk\$variant." }
    return $apk.FullName
}

function Copy-ToDist([string]$variant) {
    New-Item -ItemType Directory -Force dist | Out-Null
    $version = Get-Property gradle.properties 'nagare.versionName'
    Get-ChildItem "app\build\outputs\apk\$variant\*.apk" | ForEach-Object {
        $name = $_.Name -replace '^app-', "nagare-$version-" -replace '-unsigned', ''
        Copy-Item $_.FullName (Join-Path dist $name) -Force
    }
    Write-Host "APKs in $Root\dist:"; Get-ChildItem dist | ForEach-Object { Write-Host "  $($_.Name)" }
}

# Writes lines with LF endings and UTF-8 without a BOM, as the repository stores them (.gitattributes).
function Write-LfFile([string]$path, [string[]]$lines) {
    $full = Join-Path (Get-Location) $path
    [IO.File]::WriteAllText($full, (($lines -join "`n") + "`n"), (New-Object Text.UTF8Encoding $false))
}
