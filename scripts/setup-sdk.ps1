# Installs the Android SDK pieces Nagare needs (command-line tools, platform, build tools, platform-tools) and writes
# local.properties. Safe to run again. The build scripts run this by themselves when something is missing.
. "$PSScriptRoot\lib.ps1"
Step 'Checking Java'; Require-Java
Step 'Setting up the Android SDK'; Install-AndroidSdk
