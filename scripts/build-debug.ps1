# Builds the debug APKs (one per CPU type plus universal) into dist\, then installs the app on a phone connected
# over USB, or offers to send it over Wi-Fi. Sets up the JDK and Android SDK first if they're missing.
# Double-click "Build Nagare (debug).cmd".
. "$PSScriptRoot\lib.ps1"
Update-FromGitHub $PSCommandPath $args
Step 'Checking Java'; Require-Java
Step 'Checking the Android SDK'; Require-Sdk
Step 'Building debug APKs'; Invoke-Gradle assembleDebug
Copy-ToDist debug
Install-OrSend debug
