# Shared helpers for the PowerShell build scripts. Dot-sourced, not run.
$ErrorActionPreference = 'Stop'
$Root = Resolve-Path (Join-Path $PSScriptRoot '..')
Set-Location $Root

function Die($msg) { Write-Error "error: $msg"; exit 1 }

function Require-Java {
    if (-not (Get-Command java -ErrorAction SilentlyContinue)) { Die 'Java 17+ is required (install a JDK, e.g. Temurin 21, and put it on PATH).' }
    $line = (& java -version 2>&1 | Select-Object -First 1).ToString()
    if ($line -match 'version "(\d+)') { if ([int]$Matches[1] -lt 17) { Die "Java 17+ is required, found: $line" } }
}

function Get-SdkDir {
    if ($env:ANDROID_HOME) { return $env:ANDROID_HOME }
    if ($env:ANDROID_SDK_ROOT) { return $env:ANDROID_SDK_ROOT }
    if (Test-Path local.properties) {
        $l = Select-String -Path local.properties -Pattern '^sdk.dir=(.*)$' | Select-Object -First 1
        if ($l) { return $l.Matches[0].Groups[1].Value -replace '\\\\', '\' -replace '\\:', ':' }
    }
    return $null
}

function Require-Sdk { if (-not (Get-SdkDir)) { Die 'Android SDK not found. Run scripts\setup-sdk.ps1, or set ANDROID_HOME.' } }

function Get-Adb {
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    $sdk = Get-SdkDir
    if ($sdk -and (Test-Path "$sdk\platform-tools\adb.exe")) { return "$sdk\platform-tools\adb.exe" }
    Die 'adb not found. Run scripts\setup-sdk.ps1.'
}

function Require-Device {
    $adb = Get-Adb
    $devices = & $adb devices | Select-Object -Skip 1 | Where-Object { $_ -match "`tdevice$" }
    if (-not $devices) { Die "No device or emulator connected (check 'adb devices', enable USB debugging)." }
}

function Invoke-Gradle { & "$Root\gradlew.bat" --console=plain @args; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE } }

function Get-DeviceApk($variant) {
    $adb = Get-Adb
    $abi = (& $adb shell getprop ro.product.cpu.abi).Trim()
    $apk = Get-ChildItem "app\build\outputs\apk\$variant\app-$abi-$variant*.apk" -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $apk) { $apk = Get-ChildItem "app\build\outputs\apk\$variant\app-universal-$variant*.apk" | Select-Object -First 1 }
    return $apk.FullName
}

function Copy-ToDist($variant) {
    New-Item -ItemType Directory -Force dist | Out-Null
    $version = ((Select-String -Path gradle.properties -Pattern '^nagare.versionName=(.*)$').Matches[0].Groups[1].Value)
    Get-ChildItem "app\build\outputs\apk\$variant\*.apk" | ForEach-Object {
        $name = $_.Name -replace '^app-', "nagare-$version-" -replace '-unsigned', ''
        Copy-Item $_.FullName (Join-Path dist $name) -Force
    }
    Write-Host "APKs in $Root\dist:"; Get-ChildItem dist | ForEach-Object { Write-Host "  $($_.Name)" }
}
