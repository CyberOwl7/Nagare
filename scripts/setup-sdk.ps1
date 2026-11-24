# Installs the Android SDK pieces Nagare needs. Idempotent. Uses $env:ANDROID_HOME or %LOCALAPPDATA%\Android\Sdk.
. "$PSScriptRoot\lib.ps1"
Require-Java
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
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
'y`n' * 20 | & $sdkmanager --licenses | Out-Null
& $sdkmanager 'platform-tools' 'platforms;android-37.2' 'build-tools;37.0.0'
if (-not ((Test-Path local.properties) -and (Select-String -Path local.properties -Pattern '^sdk.dir=' -Quiet))) {
    Add-Content local.properties ("sdk.dir=" + ($sdk -replace '\\', '\\\\' -replace ':', '\:'))
}
Write-Host "Android SDK ready at $sdk"
