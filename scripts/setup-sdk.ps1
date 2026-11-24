# Installs the Android SDK pieces Nagare needs (command-line tools, platform, build tools, platform-tools).
# Idempotent. Uses ANDROID_HOME, else sdk.dir from local.properties, else %LOCALAPPDATA%\Android\Sdk (Android
# Studio's default), and writes local.properties.
. "$PSScriptRoot\lib.ps1"
Require-Java
$sdk = Get-SdkDir
if (-not $sdk) { $sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$sdkmanager = Join-Path $sdk 'cmdline-tools\latest\bin\sdkmanager.bat'
if (-not (Test-Path $sdkmanager)) {
    Write-Host "Downloading Android command-line tools into $sdk ..."
    $xml = (Invoke-WebRequest -UseBasicParsing https://dl.google.com/android/repository/repository2-1.xml).Content
    $zip = ([regex]::Matches($xml, 'commandlinetools-win-(\d+)_latest\.zip') | Sort-Object { [long]$_.Groups[1].Value } | Select-Object -Last 1).Value
    if (-not $zip) { Die "Couldn't find the command-line tools download" }
    $tmp = Join-Path ([IO.Path]::GetTempPath()) ([Guid]::NewGuid())
    New-Item -ItemType Directory $tmp | Out-Null
    Invoke-WebRequest -UseBasicParsing "https://dl.google.com/android/repository/$zip" -OutFile "$tmp\clt.zip"
    Expand-Archive "$tmp\clt.zip" $tmp
    New-Item -ItemType Directory -Force "$sdk\cmdline-tools" | Out-Null
    if (Test-Path "$sdk\cmdline-tools\latest") { Remove-Item -Recurse -Force "$sdk\cmdline-tools\latest" }
    Move-Item "$tmp\cmdline-tools" "$sdk\cmdline-tools\latest"
    Remove-Item -Recurse -Force $tmp
}

# Accept the licenses (one "y" per prompt; already accepted ones don't prompt), then install.
$ErrorActionPreference = 'Continue'
1..50 | ForEach-Object { 'y' } | & $sdkmanager --licenses *> $null
$ErrorActionPreference = 'Stop'
Invoke-Native $sdkmanager 'platform-tools' 'platforms;android-37.2' 'build-tools;37.0.0'

if (-not (Get-Property local.properties 'sdk.dir')) {
    $lines = @(if (Test-Path local.properties) { Get-Content local.properties })
    Write-LfFile local.properties ($lines + "sdk.dir=$(ConvertTo-PropertyValue $sdk)")
}
Write-Host "Android SDK ready at $sdk"
