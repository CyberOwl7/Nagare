# Nagare's build runner, for Windows, Linux and macOS. The files next to it ("Build Nagare.cmd", "Build Nagare.sh",
# ...) call it; it runs with PowerShell 7 (pwsh) and, on Windows, also with the built-in Windows PowerShell 5.1.
#
#   run.ps1 build [release|debug] [-NoInstall]  Builds the arm64-v8a APK into dist/. Asks Release or Debug (Enter =
#                                               Release) unless given. Then installs it on a phone on USB debugging and
#                                               opens it, or offers to send it over Wi-Fi (-NoInstall: build only).
#   run.ps1 rebuild                             Deletes every build output and cache, then runs the unit
#                                               tests and builds the debug and (if the release key exists) release APKs
#                                               without the build cache, re-checking dependencies. Exit code 2: the
#                                               release build was skipped for lack of a key.
#   run.ps1 test [gradle args]                  What CI runs: unit tests, Android lint and a debug build.
#   run.ps1 publish [X.Y.Z] [-Ci]               Publishes a release: bumps the version, rolls the changelog, commits and
#                                               tags, tests and builds the signed APK here, pushes, and uploads it to a
#                                               GitHub Release with gh. -Ci only bumps, tags and pushes; GitHub Actions
#                                               (.github/workflows/release.yml) then builds and publishes.
#   run.ps1 send-apk [apk]                      Serves the newest APK in dist/ (or the given one) on the local network
#                                               for the phone to download (scripts/serve-apk.js). Builds one first if
#                                               there is none or it is older than the latest changes.
#   run.ps1 setup-sdk                           Installs the Android SDK pieces and writes local.properties (CI uses it).
#   run.ps1 new-key                             Creates the release signing key (never replaces one).
#
# Build, rebuild and publish first get the checked-out branch's newest commits from GitHub (fast-forward only).
# Prerequisites (checked up front): JDK 17+ (on Windows installed with winget if missing), the Android SDK (installed
# if missing), git; Node.js for publish and send-apk; the GitHub CLI (gh) for publish. Secrets come from the
# environment or files outside the repository, never from here (see README, Scripts).
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'  # Windows PowerShell's progress bar makes Invoke-WebRequest very slow
try { [Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12 } catch { }
$AllArgs = @($args)
$Root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
Set-Location $Root

$OnWindows = $env:OS -eq 'Windows_NT'
$OnMac = [bool](Get-Variable IsMacOS -ValueOnly -ErrorAction SilentlyContinue)
$Exe = if ($OnWindows) { '.exe' } else { '' }
$UserHome = [Environment]::GetFolderPath('UserProfile')
$Gradlew = Join-Path $Root $(if ($OnWindows) { 'gradlew.bat' } else { 'gradlew' })

$AppId = 'io.github.cyberowl7.nagare'
$PlatformPackage = 'platforms/android-37.2'
$BuildToolsPackage = 'build-tools/37.0.0'
# Pinned classic command-line tools, used only when the current ones can't install the SDK packages.
$ClassicToolsBuild = '11076708'

function Die([string]$msg) { $Host.UI.WriteErrorLine("error: $msg"); exit 1 }
function Step([string]$msg) { Write-Host "`n==> $msg" -ForegroundColor Cyan }
function Note([string]$msg) { Write-Host $msg -ForegroundColor Yellow }
function Test-Interactive { return -not $env:CI }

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

# Like Invoke-Native, but doesn't stop when it fails: the caller checks $LASTEXITCODE. Output isn't piped, so
# interactive programs (winget, gh auth login) still work.
function Invoke-NativeLenient {
    $ErrorActionPreference = 'Continue'
    & $args[0] @($args | Select-Object -Skip 1)
}

# Like Invoke-Native, but returns $true/$false instead of stopping, and discards all output.
function Test-Native {
    $exe = $args[0]
    $rest = @($args | Select-Object -Skip 1)
    $ErrorActionPreference = 'Continue'
    & $exe @rest *> $null
    return $LASTEXITCODE -eq 0
}

# Runs this runner again in a separate PowerShell, so its failure (Die exits) comes back here; its exit code goes to
# $ChildExit. Called as a statement, not captured, so its output and questions reach the console. The child inherits
# this run's settings (JAVA_HOME, the NAGARE_* key variables) and doesn't pull from GitHub again.
function Invoke-Self([string[]]$runArgs) {
    $env:NAGARE_PULLED = '1'
    $ErrorActionPreference = 'Continue'
    & (Get-Process -Id $PID).Path -NoProfile -ExecutionPolicy Bypass -File $PSCommandPath @runArgs
    $script:ChildExit = $LASTEXITCODE
    Remove-Item Env:NAGARE_PULLED -ErrorAction SilentlyContinue
}

function Read-Secret([string]$prompt) {
    $secure = Read-Host $prompt -AsSecureString
    $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
    try { return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr) } finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr) }
}

# Shows a file: selected in Explorer on Windows, its path elsewhere.
function Show-File([string]$path) {
    if ($OnWindows) { Start-Process explorer.exe "/select,`"$path`"" } else { Write-Host "  $path" }
}

function Expand-Zip([string]$zip, [string]$dest) {
    New-Item -ItemType Directory -Force $dest | Out-Null
    # unzip keeps the executable bits that the SDK tools need on Linux and macOS.
    if ($OnWindows) { Expand-Archive $zip -DestinationPath $dest -Force } else { Invoke-Native unzip -q -o $zip -d $dest }
}

# --- Java ------------------------------------------------------------------------------------------------------

function Get-JavaMajor([string]$java) {
    $ErrorActionPreference = 'Continue'
    $line = & $java -version 2>&1 | ForEach-Object { "$_" } | Select-Object -First 1
    if ($line -match 'version "1\.(\d+)') { return [int]$Matches[1] }
    if ($line -match 'version "(\d+)') { return [int]$Matches[1] }
    return 0
}

# Windows: a JDK 17+ in the usual install folders (newest first), or the one that comes with Android Studio.
function Find-JdkHome {
    if (-not $OnWindows) { return $null }
    $homes = @()
    foreach ($base in "$env:ProgramFiles\Eclipse Adoptium", "$env:ProgramFiles\Microsoft", "$env:ProgramFiles\Java", "$env:ProgramFiles\Zulu") {
        $homes += @(Get-ChildItem $base -Directory -Filter 'jdk*' -ErrorAction SilentlyContinue | Sort-Object Name -Descending | ForEach-Object { $_.FullName })
    }
    $homes += "$env:ProgramFiles\Android\Android Studio\jbr", "$env:LOCALAPPDATA\Programs\Android Studio\jbr"
    foreach ($h in $homes) {
        $java = Join-Path $h 'bin\java.exe'
        if ((Test-Path $java) -and (Get-JavaMajor $java) -ge 17) { return $h }
    }
    return $null
}

# Makes sure Gradle gets a JDK 17+: JAVA_HOME or PATH if they have one; on Windows else an installed JDK or Android
# Studio's, else Temurin 21 installed with winget. Only this run's JAVA_HOME is changed, never the system settings.
function Require-Java {
    if ($env:JAVA_HOME) {
        $java = Join-Path $env:JAVA_HOME "bin/java$Exe"
        if ((Test-Path $java) -and (Get-JavaMajor $java) -ge 17) { return }
        Note "JAVA_HOME ($env:JAVA_HOME) is not a JDK 17 or newer; looking for one to use for this run."
        if (-not $OnWindows) { Remove-Item Env:JAVA_HOME }
    }
    $cmd = Get-Command java -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($cmd -and (Get-JavaMajor $cmd.Source) -ge 17) { if ($OnWindows) { Remove-Item Env:JAVA_HOME -ErrorAction SilentlyContinue }; return }
    $jdk = Find-JdkHome
    if (-not $jdk -and $OnWindows -and (Test-Interactive) -and (Get-Command winget -ErrorAction SilentlyContinue)) {
        Write-Host 'No JDK 17+ found. Installing Temurin JDK 21 with winget...'
        Invoke-NativeLenient winget install --id EclipseAdoptium.Temurin.21.JDK -e --accept-package-agreements --accept-source-agreements
        $jdk = Find-JdkHome
    }
    if (-not $jdk) { Die 'Java 17+ is required. Install a JDK (e.g. Temurin 21 from adoptium.net) and put it on PATH or set JAVA_HOME, then run this again.' }
    $env:JAVA_HOME = $jdk
    Write-Host "Using the JDK in $jdk"
}

function Get-JdkTool([string]$name) {
    if ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME "bin/$name$Exe"))) { return (Join-Path $env:JAVA_HOME "bin/$name$Exe") }
    $cmd = Get-Command $name -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($cmd) { return $cmd.Source }
    Die "$name (part of the JDK) not found."
}

# --- Properties files ------------------------------------------------------------------------------------------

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

# Writes lines with LF endings and UTF-8 without a BOM, as the repository stores them (.gitattributes).
function Write-LfFile([string]$path, [string[]]$lines) {
    $full = Join-Path (Get-Location) $path
    [IO.File]::WriteAllText($full, (($lines -join "`n") + "`n"), (New-Object Text.UTF8Encoding $false))
}

# --- Android SDK -----------------------------------------------------------------------------------------------

function Get-SdkDir {
    if ($env:ANDROID_HOME) { return $env:ANDROID_HOME }
    if ($env:ANDROID_SDK_ROOT) { return $env:ANDROID_SDK_ROOT }
    return Get-Property (Join-Path $Root 'local.properties') 'sdk.dir'
}

# The packages the build needs, and a file that shows each one is installed.
function Get-SdkPackages {
    return @(
        @{ Name = 'platform-tools'; Check = "platform-tools/adb$Exe" },
        @{ Name = $PlatformPackage; Check = "$PlatformPackage/android.jar" },
        @{ Name = $BuildToolsPackage; Check = "$BuildToolsPackage/source.properties" }
    )
}

function Get-MissingSdkPackages([string]$sdk) {
    return @(Get-SdkPackages | Where-Object { -not (Test-Path (Join-Path $sdk $_.Check)) } | ForEach-Object { $_.Name })
}

function Test-SdkLicense([string]$sdk) { return Test-Path (Join-Path $sdk 'licenses/android-sdk-license') }

function Install-WithAndroidCli([string]$cli, [string]$sdk, [string[]]$packages) {
    Write-Host "Using the Android CLI: $cli"
    $ErrorActionPreference = 'Continue'  # it prints notices to stderr; what got installed is checked afterwards
    1..30 | ForEach-Object { 'y' } | & $cli "--sdk=$sdk" sdk install @packages
}

function Install-WithSdkManager([string]$tool, [string]$sdk, [string[]]$packages) {
    Write-Host "Using sdkmanager: $tool"
    $legacy = @($packages | ForEach-Object { $_ -replace '/', ';' })  # sdkmanager wants platforms;android-37.2
    $ErrorActionPreference = 'Continue'
    1..30 | ForEach-Object { 'y' } | & $tool "--sdk_root=$sdk" --licenses *> $null
    1..30 | ForEach-Object { 'y' } | & $tool "--sdk_root=$sdk" @legacy
}

# Installs the command-line tools and the SDK packages the build needs, and writes local.properties. Skips what is
# already there. Uses ANDROID_HOME, else sdk.dir from local.properties, else Android Studio's default folder
# (%LOCALAPPDATA%\Android\Sdk on Windows, ~/Android/Sdk elsewhere).
function Install-AndroidSdk {
    $os = if ($OnWindows) { 'win' } elseif ($OnMac) { 'mac' } else { 'linux' }
    $sdk = Get-SdkDir
    if (-not $sdk) { $sdk = if ($OnWindows) { Join-Path $env:LOCALAPPDATA 'Android\Sdk' } else { Join-Path $UserHome 'Android/Sdk' } }
    New-Item -ItemType Directory -Force $sdk | Out-Null
    $bin = Join-Path $sdk 'cmdline-tools/latest/bin'
    if (-not (Test-Path $bin)) {
        Write-Host "Downloading the Android command-line tools into $sdk ..."
        $xml = (Invoke-WebRequest -UseBasicParsing https://dl.google.com/android/repository/repository2-1.xml).Content
        $zip = ([regex]::Matches($xml, "commandlinetools-$os-(\d+)_latest\.zip") | Sort-Object { [long]$_.Groups[1].Value } | Select-Object -Last 1).Value
        if (-not $zip) { Die "Couldn't find the command-line tools download" }
        $tmp = Join-Path ([IO.Path]::GetTempPath()) ([Guid]::NewGuid())
        New-Item -ItemType Directory $tmp | Out-Null
        Invoke-WebRequest -UseBasicParsing "https://dl.google.com/android/repository/$zip" -OutFile (Join-Path $tmp 'clt.zip')
        Expand-Zip (Join-Path $tmp 'clt.zip') $tmp
        New-Item -ItemType Directory -Force (Join-Path $sdk 'cmdline-tools') | Out-Null
        if (Test-Path (Join-Path $sdk 'cmdline-tools/latest')) { Remove-Item -Recurse -Force (Join-Path $sdk 'cmdline-tools/latest') }
        Move-Item (Join-Path $tmp 'cmdline-tools') (Join-Path $sdk 'cmdline-tools/latest')
        Remove-Item -Recurse -Force $tmp
    }

    $all = @(Get-SdkPackages | ForEach-Object { $_.Name })
    if ((Get-MissingSdkPackages $sdk).Count -eq 0 -and (Test-SdkLicense $sdk)) {
        Write-Host "SDK packages are installed: $($all -join ', ')"
    } else {
        Write-Host 'Installing SDK packages and accepting their licenses (the first time is a big download)...'
        # Newer command-line tools replace sdkmanager with the "android" CLI ("android sdk install"); sdkmanager is
        # then only a deprecated wrapper. Use the new CLI when it is there.
        $cliNames = if ($OnWindows) { @('android.exe', 'android.bat', 'android.cmd') } else { @('android') }
        $sdkmanager = Join-Path $bin $(if ($OnWindows) { 'sdkmanager.bat' } else { 'sdkmanager' })
        $cli = $cliNames | ForEach-Object { Join-Path $bin $_ } | Where-Object { Test-Path $_ } | Select-Object -First 1
        if ($cli) { Install-WithAndroidCli $cli $sdk $all }
        elseif (Test-Path $sdkmanager) { Install-WithSdkManager $sdkmanager $sdk $all }

        # Last resort: the classic command-line tools in a folder of their own (outside the SDK, so Android Studio's
        # copy is left alone), driving the same SDK with --sdk_root.
        if ((Get-MissingSdkPackages $sdk).Count -gt 0 -or -not (Test-SdkLicense $sdk)) {
            $classicDir = if ($OnWindows) { Join-Path $env:LOCALAPPDATA 'Nagare\cmdline-tools-classic' } else { Join-Path $UserHome '.cache/nagare/cmdline-tools-classic' }
            $classic = Join-Path $classicDir $(if ($OnWindows) { 'cmdline-tools/bin/sdkmanager.bat' } else { 'cmdline-tools/bin/sdkmanager' })
            if (-not (Test-Path $classic)) {
                Write-Host 'Getting the classic sdkmanager to finish the install...'
                $zip = Join-Path ([IO.Path]::GetTempPath()) 'nagare-cmdline-tools-classic.zip'
                Invoke-WebRequest -UseBasicParsing "https://dl.google.com/android/repository/commandlinetools-$os-${ClassicToolsBuild}_latest.zip" -OutFile $zip
                if (Test-Path $classicDir) { Remove-Item $classicDir -Recurse -Force }
                Expand-Zip $zip $classicDir
                Remove-Item $zip -Force
            }
            Install-WithSdkManager $classic $sdk $all
        }

        $missing = Get-MissingSdkPackages $sdk
        if ($missing.Count -gt 0) {
            Die "These Android SDK packages are still missing in ${sdk}: $($missing -join ', '). Install them in Android Studio > Settings > Languages & Frameworks > Android SDK, then run this again."
        }
        if (-not (Test-SdkLicense $sdk)) { Note "No accepted SDK license found in $sdk/licenses. If Gradle complains about licenses, accept them once in Android Studio's SDK Manager." }
        Write-Host 'SDK packages are installed.'
    }

    if (-not (Get-Property local.properties 'sdk.dir')) {
        $lines = @(if (Test-Path local.properties) { Get-Content local.properties })
        Write-LfFile local.properties ($lines + "sdk.dir=$(ConvertTo-PropertyValue $sdk)")
    }
    Write-Host "Android SDK ready at $sdk"
}

# Sets up the SDK first if it isn't (fully) there yet.
function Require-Sdk {
    $sdk = Get-SdkDir
    if ($sdk -and (Test-Path $sdk) -and (Get-MissingSdkPackages $sdk).Count -eq 0 -and (Test-SdkLicense $sdk)) { return }
    Install-AndroidSdk
}

# --- Building --------------------------------------------------------------------------------------------------

# Build commands call this first, so they always build the latest pull: gets the checked-out branch's newest commits
# from GitHub (fast-forward only) and, if that changed anything, runs this runner again with $RunArgs so its new
# version is used (the .cmd files call it through the "pull" command and re-run themselves). Skips quietly without git,
# outside a git checkout or on a detached HEAD. If the pull fails (offline, local commits, uncommitted changes in the
# way), it warns and builds the local copy; it never stashes, resets or discards anything.
function Update-FromGitHub([object[]]$RunArgs) {
    # NAGARE_PULLED is set by the .cmd launchers and for runs started from this one.
    if ($env:NAGARE_PULLED) { return }
    if (-not (Get-Command git -ErrorAction SilentlyContinue) -or -not (Test-Path (Join-Path $Root '.git'))) { return }
    $ErrorActionPreference = 'Continue'
    $branch = "$(git symbolic-ref --short -q HEAD 2>$null)".Trim()
    if ($LASTEXITCODE -ne 0 -or -not $branch) { return }
    $before = "$(git rev-parse HEAD)".Trim()
    Step "Getting the latest $branch from GitHub"
    $out = @(git pull --ff-only origin $branch 2>&1 | ForEach-Object { "$_" })
    if ($LASTEXITCODE -ne 0) {
        $text = $out -join "`n"
        $why = ''
        if ($text -match 'would be overwritten|commit your changes') { $why = ' (you have uncommitted changes in files it would update)' }
        elseif ($text -match 'fast-forward|diverg') { $why = " (this branch has local commits that aren't on GitHub)" }
        elseif ($text -match "couldn't find remote ref") { $why = " (the branch isn't on GitHub)" }
        elseif ($text -match 'resolve host|unable to access|Could not read from remote') { $why = " (GitHub couldn't be reached; offline?)" }
        Note "Warning: couldn't get the latest $branch from GitHub$why."
        Note 'Building the local copy, which may not be the latest. Git said:'
        $out | Where-Object { $_ -notmatch '^hint:' } | Select-Object -Last 5 | ForEach-Object { Write-Host "  $_" }
        return
    }
    if ("$(git rev-parse HEAD)".Trim() -eq $before) { Write-Host 'Already up to date.'; return }
    Write-Host "Updated to $("$(git log -1 --format='%h %s')".Trim())."
    if ($RunArgs) {
        Write-Host 'Restarting with the new scripts.'
        Invoke-Self $RunArgs
        exit $ChildExit
    }
}

function Invoke-Gradle {
    if (-not (Test-Path $Gradlew)) { Die "$(Split-Path -Leaf $Gradlew) not found in $Root" }
    Invoke-Native $Gradlew --console=plain @args
}

# Like Invoke-Gradle, but returns whether it passed instead of stopping.
function Test-Gradle {
    $ErrorActionPreference = 'Continue'
    & $Gradlew --console=plain @args | Out-Host
    return $LASTEXITCODE -eq 0
}

function Get-Version { return Get-Property gradle.properties 'nagare.versionName' }

# Copies the APKs to dist/ as nagare-<version>-<abi>-<variant>.apk and prints them with the version and build ID
# (the git short sha, plus -dirty.<hash> for uncommitted changes; computed by buildSrc/BuildId.kt into BuildConfig).
function Copy-ToDist([string]$variant) {
    New-Item -ItemType Directory -Force dist | Out-Null
    $version = Get-Version
    Get-ChildItem "app/build/outputs/apk/$variant/*.apk" | ForEach-Object {
        $name = $_.Name -replace '^app-', "nagare-$version-" -replace '-unsigned', ''
        Copy-Item $_.FullName (Join-Path dist $name) -Force
    }
    $id = Get-ChildItem -Recurse "app/build/generated/source/buildConfig/$variant" -Filter BuildConfig.java -ErrorAction SilentlyContinue |
        Select-String -Pattern 'BUILD_ID = "([^"]*)"' | Select-Object -First 1 | ForEach-Object { $_.Matches[0].Groups[1].Value }
    if (-not $id) { $id = 'unknown' }
    Write-Host "`nNagare $version (build $id), $variant APK:"
    Get-ChildItem "dist/nagare-$version-*-$variant.apk" | ForEach-Object { Write-Host "  $($_.FullName)" -ForegroundColor Green }
}

# --- Release key -----------------------------------------------------------------------------------------------

$KeyDir = Join-Path $UserHome '.android'
$DefaultKeystore = Join-Path $KeyDir 'nagare-release.jks'
$PasswordFile = Join-Path $KeyDir 'nagare-release.password.txt'  # outside the repository; never committed

function Save-PasswordFile([string]$password) {
    Set-Content -Path $PasswordFile -Value $password -NoNewline
    if (-not $OnWindows) { Invoke-Native chmod 600 $PasswordFile }
}

# Finds the release key and its passwords, checks that they open it, and passes them to Gradle through the
# NAGARE_* environment variables of this run. The key defaults to ~/.android/nagare-release.jks; without it,
# New-ReleaseKey offers to create one. The NAGARE_KEYSTORE, NAGARE_KEYSTORE_PASSWORD, NAGARE_KEY_ALIAS and
# NAGARE_KEY_PASSWORD environment variables override it. The password file holds the store password on line 1 and,
# only if it differs, the key password on line 2.
function Resolve-ReleaseSigning {
    $jks = if ($env:NAGARE_KEYSTORE) { $env:NAGARE_KEYSTORE } else { $DefaultKeystore }
    if (-not (Test-Path $jks)) {
        if ($env:NAGARE_KEYSTORE -or -not (Test-Interactive)) { Die "Release key not found at $jks." }
        New-ReleaseKey
    }
    $jks = (Resolve-Path $jks).Path
    $alias = if ($env:NAGARE_KEY_ALIAS) { $env:NAGARE_KEY_ALIAS } else { 'nagare' }
    $keyPassword = $env:NAGARE_KEY_PASSWORD
    if ($env:NAGARE_KEYSTORE_PASSWORD) {
        $password = $env:NAGARE_KEYSTORE_PASSWORD
    } elseif (Test-Path $PasswordFile) {
        $lines = @(Get-Content $PasswordFile)
        $password = $lines[0].Trim()
        if ($lines.Count -gt 1 -and $lines[1].Trim() -and -not $keyPassword) { $keyPassword = $lines[1].Trim() }
    } else {
        if (-not (Test-Interactive)) { Die 'NAGARE_KEYSTORE_PASSWORD is not set.' }
        $password = Read-Secret 'Release key password (nothing shows while typing; pasting works)'
        if (-not $password) { Die 'No password entered.' }
        $save = Read-Host "Remember it in $PasswordFile so next time is one click? (y/N)"
        if ($save -match '^[yY]') { Save-PasswordFile $password; Write-Host 'Saved.' }
    }
    $sameKeyPassword = -not $keyPassword
    if ($sameKeyPassword) { $keyPassword = $password }

    $keytool = Get-JdkTool keytool
    $ErrorActionPreference = 'Continue'  # keytool writes errors to stderr; they're handled here
    $list = & $keytool -list -keystore $jks -storepass $password 2>&1 | Out-String
    $tries = 0
    while ($LASTEXITCODE -ne 0 -and $tries -lt 3 -and (Test-Interactive)) {
        $tries++
        Note $list.Trim()
        Note "That password doesn't open the key file (attempt $tries of 3). Type it again."
        $password = Read-Secret 'Release key STORE password'
        if ($sameKeyPassword) { $keyPassword = $password }
        $list = & $keytool -list -keystore $jks -storepass $password 2>&1 | Out-String
        if ($LASTEXITCODE -eq 0) {
            $save = Read-Host "Correct. Save it to $PasswordFile for next time? (Y/n)"
            if ($save -notmatch '^[nN]') { Save-PasswordFile $password; Write-Host 'Saved.' }
        }
    }
    if ($LASTEXITCODE -ne 0) {
        Write-Host $list
        Die "keytool can't open $jks with that store password (see above). Delete $PasswordFile and run again to re-enter it."
    }
    $aliases = @([regex]::Matches($list, '(?m)^(.+?),\s.*?,\s*(PrivateKeyEntry|trustedCertEntry)') | ForEach-Object { $_.Groups[1].Value.Trim() })
    if ($aliases -notcontains $alias) {
        if ($aliases.Count -eq 1) { $alias = $aliases[0]; Write-Host "Using the key's only alias: $alias" }
        else { Die "Alias '$alias' isn't in the key file. Set NAGARE_KEY_ALIAS to one of: $($aliases -join ', ')" }
    }
    $tmpP12 = Join-Path ([IO.Path]::GetTempPath()) 'nagare-keycheck.p12'
    Remove-Item $tmpP12 -Force -ErrorAction SilentlyContinue
    $chk = & $keytool -importkeystore -noprompt -srckeystore $jks -srcstorepass $password -srcalias $alias -srckeypass $keyPassword `
        -destkeystore $tmpP12 -deststoretype PKCS12 -deststorepass checkonly -destkeypass checkonly 2>&1 | Out-String
    $chkExit = $LASTEXITCODE
    Remove-Item $tmpP12 -Force -ErrorAction SilentlyContinue
    $ErrorActionPreference = 'Stop'
    if ($chkExit -ne 0) {
        Write-Host $chk
        Die "The store password works, but the key password for '$alias' doesn't. If they differ, put the key password on line 2 of $PasswordFile (or set NAGARE_KEY_PASSWORD)."
    }
    Write-Host "Key, alias and passwords are OK ($jks)."
    $env:NAGARE_KEYSTORE = $jks
    $env:NAGARE_KEYSTORE_PASSWORD = $password
    $env:NAGARE_KEY_ALIAS = $alias
    $env:NAGARE_KEY_PASSWORD = $keyPassword
}

# Creates the release key at $DefaultKeystore with a random password saved next to it, after a warning and only when
# the user agrees. Never replaces an existing key: a phone only accepts updates signed with the key it has.
function New-ReleaseKey {
    if (Test-Path $DefaultKeystore) { Die "A release key already exists at $DefaultKeystore; it is never replaced." }
    if (-not (Test-Interactive)) { Die 'Creating a release key needs an interactive run.' }
    Note "No release key found at $DefaultKeystore."
    Write-Host 'Release builds must be signed with the same key every time: phones only install an update signed with'
    Write-Host 'the key of the version they have. If you have the key somewhere (a backup, another computer), answer N and'
    Write-Host "copy nagare-release.jks and nagare-release.password.txt into $KeyDir instead."
    $answer = Read-Host 'Create a NEW release key now? (y/N)'
    if ($answer -notmatch '^[yY]') { Die "No release key. Copy yours to $DefaultKeystore, or run this again and answer y to create one." }
    New-Item -ItemType Directory -Force $KeyDir | Out-Null
    # Random password of letters and digits, so it is safe in every shell and in GitHub secrets.
    $chars = [char[]]((48..57) + (65..90) + (97..122))
    $bytes = New-Object byte[] 24
    [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
    $password = -join ($bytes | ForEach-Object { $chars[$_ % $chars.Length] })
    $keytool = Get-JdkTool keytool
    $ErrorActionPreference = 'Continue'  # keytool writes progress and warnings to stderr
    $out = & $keytool -genkeypair -v -keystore $DefaultKeystore -alias nagare -keyalg RSA -keysize 4096 -validity 10000 `
        -storetype PKCS12 -storepass $password -keypass $password -dname 'CN=Nagare' 2>&1 | Out-String
    $gen = $LASTEXITCODE
    $ErrorActionPreference = 'Stop'
    if ($gen -ne 0 -or -not (Test-Path $DefaultKeystore)) { Write-Host $out; Die 'keytool could not create the key (see above).' }
    if (-not (Test-Native $keytool -list -keystore $DefaultKeystore -storepass $password -alias nagare)) {
        Die "The new key doesn't open with its own password; something is wrong with keytool. Delete $DefaultKeystore and run this again."
    }
    Save-PasswordFile $password
    Write-Host "`nNew release key created: $DefaultKeystore" -ForegroundColor Green
    Write-Host "Its password is in $PasswordFile."
    Note 'BACK UP BOTH FILES NOW (cloud drive + USB stick). If the key is lost, installed apps can never be updated.'
    Write-Host 'Releases built by GitHub Actions (run.ps1 publish X.Y.Z -Ci) need it as repository secrets too:'
    Write-Host '  NAGARE_KEYSTORE_BASE64 = the .jks as base64 (PowerShell: [Convert]::ToBase64String([IO.File]::ReadAllBytes("<the .jks>"));'
    Write-Host '                           Linux: base64 -w0 <the .jks>; macOS: base64 -i <the .jks>)'
    Write-Host '  NAGARE_KEYSTORE_PASSWORD and NAGARE_KEY_PASSWORD = the password file''s text; NAGARE_KEY_ALIAS = nagare'
}

# --- GitHub CLI ------------------------------------------------------------------------------------------------

# Makes sure the GitHub CLI (gh) is installed and logged in: on Windows offers to install it with winget; runs gh auth
# login if needed.
function Require-Gh {
    if (-not (Get-Command gh -ErrorAction SilentlyContinue) -and $OnWindows -and (Test-Interactive) -and (Get-Command winget -ErrorAction SilentlyContinue)) {
        $answer = Read-Host 'The GitHub CLI (gh) is needed to publish. Install it now with winget? (Y/n)'
        if ($answer -notmatch '^[nN]') {
            Invoke-NativeLenient winget install --id GitHub.cli -e --accept-package-agreements --accept-source-agreements
            # winget updates the PATH of new windows only; add it to this one's.
            $env:Path += ';' + [Environment]::GetEnvironmentVariable('Path', 'Machine') + ';' + [Environment]::GetEnvironmentVariable('Path', 'User')
        }
    }
    if (-not (Get-Command gh -ErrorAction SilentlyContinue)) { Die "The GitHub CLI (gh) is needed to publish. Install it (https://cli.github.com; Windows: winget install GitHub.cli), then run this again." }
    if (-not (Test-Native gh auth status)) {
        if (Test-Interactive) {
            Note 'The GitHub CLI is not logged in to GitHub yet. Logging in now (Enter takes its suggested answers):'
            Invoke-NativeLenient gh auth login
        }
        if (-not (Test-Native gh auth status)) { Die "The GitHub CLI isn't logged in. Run 'gh auth login', then run this again." }
    }
}

# --- Phone -----------------------------------------------------------------------------------------------------

function Find-Adb {
    $cmd = Get-Command adb -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($cmd) { return $cmd.Source }
    $sdk = Get-SdkDir
    if ($sdk -and (Test-Path (Join-Path $sdk "platform-tools/adb$Exe"))) { return (Join-Path $sdk "platform-tools/adb$Exe") }
    return $null
}

function Test-PhoneConnected([string]$adb) {
    if (-not $adb) { return $false }
    $ErrorActionPreference = 'Continue'
    return [bool](& $adb devices 2>$null | Select-Object -Skip 1 | Where-Object { "$_" -match "`tdevice$" })
}

# Newest arm64-v8a APK in dist/ (the only one built), optionally of one variant.
function Find-Apk([string]$variant = '*') {
    return Get-ChildItem "dist/nagare-*-arm64-v8a-$variant.apk" -ErrorAction SilentlyContinue | Sort-Object LastWriteTime -Descending | Select-Object -First 1
}

# Whether the APK is older than the latest commit or an uncommitted change.
function Test-ApkStale($apk) {
    if (-not (Get-Command git -ErrorAction SilentlyContinue) -or -not (Test-Path (Join-Path $Root '.git'))) { return $false }
    $ErrorActionPreference = 'Continue'
    $ct = "$(git log -1 --format=%ct 2>$null)".Trim()
    if ($ct -match '^\d+$' -and $apk.LastWriteTimeUtc -lt [DateTimeOffset]::FromUnixTimeSeconds([long]$ct).UtcDateTime) { return $true }
    foreach ($line in @(git status --porcelain 2>$null)) {
        $path = ("$line".Substring(3) -split ' -> ')[-1].Trim('"')
        if ((Test-Path -LiteralPath $path) -and (Get-Item -LiteralPath $path).LastWriteTimeUtc -gt $apk.LastWriteTimeUtc) { return $true }
    }
    return $false
}

# Serves an APK on the local network until the phone has downloaded it (scripts/serve-apk.js).
function Send-ApkOverWifi($apk) {
    if (-not (Get-Command node -ErrorAction SilentlyContinue)) {
        Note 'Sending over Wi-Fi needs Node.js. Install Node LTS from nodejs.org, or copy the APK to the phone yourself:'
        Show-File $apk.FullName
        return
    }
    if ($apk.Name -match '-debug\.apk$') { Note 'This is a DEBUG build. It installs as a second Nagare app next to the release one, not over it.' }
    Invoke-Native node (Join-Path $PSScriptRoot 'serve-apk.js') $apk.FullName
}

# After a build: installs the APK over USB and opens the app. Without a phone on USB debugging, offers to send the
# APK over Wi-Fi instead, or shows it.
function Install-OrSend([string]$variant) {
    if (-not (Test-Interactive)) { return }
    $adb = Find-Adb
    if (Test-PhoneConnected $adb) {
        Step 'Installing on the connected phone'
        $apk = Find-Apk $variant
        $ErrorActionPreference = 'Continue'
        $out = & $adb install -r $apk.FullName 2>&1 | Out-String
        $ErrorActionPreference = 'Stop'
        Write-Host $out.Trim()
        if ($out -match 'INSTALL_FAILED_UPDATE_INCOMPATIBLE') {
            Note 'The app on the phone was signed with a different key. Uninstall it there (your AniList list stays on AniList; local progress is lost), then run this again.'
        } elseif ($out -match 'Success') {
            $package = if ($variant -eq 'debug') { "$AppId.debug" } else { $AppId }
            Invoke-NativeLenient $adb shell am start -n "$package/$AppId.MainActivity" *> $null
            Write-Host 'Installed and opened on the phone.' -ForegroundColor Green
        }
        return
    }
    $apk = Find-Apk $variant
    Write-Host "`nNo phone connected over USB debugging."
    $send = Read-Host 'Send the APK to the phone over Wi-Fi instead (no debugging needed)? (Y/n)'
    if ($send -match '^[nN]') { Show-File $apk.FullName }
    else { Send-ApkOverWifi $apk }
}

# --- Commands --------------------------------------------------------------------------------------------------

function Invoke-Build([string[]]$opts) {
    $variant = ''; $noInstall = $false
    foreach ($o in $opts) {
        if ("$o" -in '-NoInstall', '--no-install') { $noInstall = $true } elseif (-not $variant) { $variant = "$o".Trim().ToLower() }
    }
    if (-not $variant) {
        $variant = 'release'
        while (Test-Interactive) {
            $answer = "$(Read-Host 'Release or Debug? [R/d]')".Trim()
            if (-not $answer -or $answer -match '^[rR]') { break }
            if ($answer -match '^[dD]') { $variant = 'debug'; break }
            Note 'Type R (or just press Enter) for release, D for debug.'
        }
    }
    if ($variant -notin 'release', 'debug') { Die "Unknown build type '$variant': use release or debug." }
    Update-FromGitHub (@('build', $variant) + @(if ($noInstall) { '-NoInstall' }))
    Step 'Checking Java'; Require-Java
    Step 'Checking the Android SDK'; Require-Sdk
    if ($variant -eq 'release') {
        Step 'Checking the release key'; Resolve-ReleaseSigning
        if (-not $env:ANILIST_CLIENT_ID) { Note 'ANILIST_CLIENT_ID is not set, so users must enter their own AniList client ID in Settings.' }
        Step 'Building signed release APKs'; Invoke-Gradle assembleRelease
    } else {
        Step 'Building debug APKs'; Invoke-Gradle assembleDebug
    }
    Copy-ToDist $variant
    if (-not $noInstall -and (Test-Interactive)) {
        Install-OrSend $variant
        Write-Host "`nBuilt: $((Find-Apk $variant).FullName)" -ForegroundColor Green
    }
}

# Deletes a folder for rebuild. If a file in it is open, stops the Gradle and Kotlin daemons once (they're the usual
# holders, and stopping them also ends other projects' builds, which is why it isn't done up front) and tries again.
function Remove-Locked([string]$path) {
    try { Remove-Item -Recurse -Force $path; return } catch { }
    if (-not $script:DaemonsStopped) {
        $script:DaemonsStopped = $true
        Note "  A file in it is open; stopping the Gradle and Kotlin daemons (this also ends other projects' builds running now)."
        Invoke-NativeLenient $Gradlew --stop *> $null
        if ($OnWindows) {
            Get-CimInstance Win32_Process -Filter "Name = 'java.exe'" -ErrorAction SilentlyContinue |
                Where-Object { $_.CommandLine -match 'KotlinCompileDaemon' } |
                ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
        }
        Start-Sleep -Seconds 2
    }
    try { Remove-Item -Recurse -Force $path }
    catch { Die "Couldn't delete ${path}: a program has a file in it open. Close Android Studio and any window or app using it, then run this again (it picks up where it stopped). $($_.Exception.Message)" }
}

# Never touches the release key, local.properties or your changes.
function Invoke-Rebuild {
    Update-FromGitHub @('rebuild')
    Step 'Checking Java'; Require-Java
    Step 'Checking the Android SDK'; Require-Sdk

    Step 'Deleting build outputs and caches'
    # Gradle and Kotlin daemons are shared by every project on this computer: `gradlew --stop` and killing the Kotlin
    # daemon also end other projects' builds running at the time (and theirs end ours: "Gradle build daemon has been
    # stopped: stop command received"). So they're stopped only when one holds a file that has to go.
    $names = 'build', '.gradle', '.kotlin', '.cxx', '.externalNativeBuild'
    $dirs = @(Get-ChildItem -Path $Root -Directory -Force -Recurse -ErrorAction SilentlyContinue |
        Where-Object { $names -contains $_.Name -and $_.FullName -notmatch '[\\/]\.git([\\/]|$)' } |
        Sort-Object { $_.FullName.Length })
    $deleted = @()
    foreach ($d in $dirs) {
        if ($deleted | Where-Object { $d.FullName.StartsWith("$_$([IO.Path]::DirectorySeparatorChar)") }) { continue }
        Write-Host "  $($d.FullName.Substring($Root.Length + 1))"
        Remove-Locked $d.FullName
        $deleted += $d.FullName
    }
    if (Test-Path dist) { Remove-Locked (Join-Path $Root dist) }

    $tasks = @(':buildSrc:test', 'test', 'assembleDebug'); $skipped = $null
    $jks = if ($env:NAGARE_KEYSTORE) { $env:NAGARE_KEYSTORE } else { $DefaultKeystore }
    if (Test-Path $jks) {
        Step 'Checking the release key'; Resolve-ReleaseSigning
        $tasks += 'assembleRelease'
    } else {
        $skipped = "release key not found at $jks (a release build creates one)"
    }
    if (-not $env:ANILIST_CLIENT_ID -and -not $skipped) { Note 'ANILIST_CLIENT_ID is not set, so users must enter their own AniList client ID in Settings.' }

    Step "Running $($tasks -join ', ')"; Invoke-Gradle --no-build-cache --refresh-dependencies @tasks
    Copy-ToDist debug
    if ($skipped) { Note "`nRelease build SKIPPED: $skipped"; exit 2 }
    Copy-ToDist release
}

function Invoke-Test([string[]]$gradleArgs) {
    Step 'Checking Java'; Require-Java
    Step 'Checking the Android SDK'; Require-Sdk
    Step 'Tests, lint and debug build'; Invoke-Gradle :buildSrc:test test lintDebug assembleDebug @gradleArgs
    Write-Host "`nAll checks passed." -ForegroundColor Green
}

function Invoke-SendApk([string[]]$opts) {
    if ($opts.Count -gt 0) {
        if (-not (Test-Path -LiteralPath $opts[0])) { Die "APK not found: $($opts[0])" }
        $apk = Get-Item -LiteralPath $opts[0]
    } else {
        $apk = Find-Apk
        $reason = $null
        if (-not $apk) { $reason = 'No APK built yet.' }
        elseif (Test-ApkStale $apk) { $reason = "The newest APK ($($apk.Name)) is older than the latest changes." }
        if ($reason) {
            $buildArgs = @('build', '-NoInstall')
            if ($apk -and $apk.Name -match '-(release|debug)\.apk$') { $buildArgs = @('build', $Matches[1], '-NoInstall') }
            $answer = if (Test-Interactive) { Read-Host "$reason Build it now? (Y/n)" } else { 'y' }
            if ($answer -match '^[nN]') {
                if (-not $apk) { Write-Host 'Nothing sent.'; exit 0 }
                Note 'Sending the older APK.'
            } else {
                Invoke-Self $buildArgs
                if ($ChildExit -ne 0) { Die 'The build failed (see above), so there is nothing to send.' }
                $apk = Find-Apk
                if (-not $apk) { Die 'The build made no arm64-v8a APK in dist/.' }
            }
        }
    }
    Write-Host "Newest APK: $($apk.FullName)  (built $($apk.LastWriteTime))" -ForegroundColor Cyan
    Send-ApkOverWifi $apk
}

# Publishes a release. Default (Publish release.cmd/.sh): this computer builds the signed APKs and publishes the
# GitHub Release itself through the GitHub CLI (gh).
#  1. Checks before changing anything: gh is installed and logged in, main is checked out, clean and up to date with
#     GitHub (pulls if it is only behind), Java, the Android SDK, the release key (offers to create one if there is
#     none) and the AniList client ID.
#  2. Suggests the next version: gradle.properties' version if it's newer than every v* tag here and on GitHub (PRs
#     bump it ahead of a release), else a patch bump of the newest tag (Enter takes it). An existing tag is refused,
#     with the next free version suggested.
#  3. Shows what it will do and asks to go ahead.
#  4. Bumps the version, rolls changelog fragments into CHANGELOG.md, commits and tags vX.Y.Z here (the tag is marked
#     [local-build], so .github/workflows/release.yml doesn't build it again), runs the tests and builds the signed
#     APKs, so their build ID is the release commit. If the tests or the build fail, the commit and tag are undone and
#     nothing was pushed.
#  5. Pushes main and the tag, then creates the GitHub Release with the APKs and this version's CHANGELOG.md section.
# If the push or the upload fails, run it again: it finds the unfinished release (its [local-build] tag at HEAD, not
# pushed, or pushed without a complete GitHub Release) and finishes that one (gh release upload --clobber into an
# existing release) instead of making a new tag.
# With -Ci: the same checks of main, then bumps, commits, tags and pushes; GitHub Actions builds and publishes the APKs.
function Invoke-Publish([string[]]$opts) {
    $Version = ''; $Local = $true
    foreach ($w in $opts) {
        if ("$w" -in '-Ci', '--ci') { $Local = $false }
        elseif ("$w" -in '-Local', '--local') { }
        elseif (-not $Version) { $Version = "$w" }
    }
    $fromArgument = [bool]$Version
    if (-not (Get-Command git -ErrorAction SilentlyContinue)) { Die 'git is required (install it from git-scm.com).' }
    if (-not (Get-Command node -ErrorAction SilentlyContinue)) { Die 'Node.js is required (for scripts/changelog.js): install Node LTS from nodejs.org.' }
    if ($Local) { Step 'Checking the GitHub CLI'; Require-Gh }
    $branch = "$(Invoke-Native git rev-parse --abbrev-ref HEAD)".Trim()
    if ($branch -ne 'main') { Die "Releases are made from main (this is $branch). Switch with 'git checkout main', then run this again." }
    if (Invoke-Native git status --porcelain) { Die 'There are uncommitted changes. Commit or stash them first, then run this again.' }
    Update-FromGitHub (@('publish') + @(if ($fromArgument) { $Version }) + @(if (-not $Local) { '-Ci' }))
    Invoke-Native git fetch -q origin main
    $originMain = "$(Invoke-Native git rev-parse origin/main)".Trim()
    $remoteTags = @(Invoke-Native git ls-remote --tags --refs origin | ForEach-Object { "$_" -replace '^.*refs/tags/', '' })
    $taken = @(@(Invoke-Native git tag -l 'v*') + $remoteTags | Where-Object { $_ } | ForEach-Object { "$_".Trim() })
    $current = Get-Version
    $head = "$(Invoke-Native git rev-parse HEAD)".Trim()

    function Get-ReleaseApks([string]$ver) {
        return @(Get-ChildItem "dist/nagare-$ver-*-release.apk" -ErrorAction SilentlyContinue | ForEach-Object { $_.FullName })
    }

    # Whether the GitHub Release of $tag exists and has the arm64-v8a APK.
    function Test-ReleaseComplete([string]$tag) {
        $ErrorActionPreference = 'Continue'
        $names = @(& gh release view $tag --json assets --jq '.assets[].name' 2>$null)
        return ($LASTEXITCODE -eq 0 -and ($names -match '-arm64-v8a-release\.apk$'))
    }

    # What a build here needs, checked before anything changes. Child runs inherit the settings.
    function Test-LocalBuild {
        Step 'Checking Java'; Require-Java
        Step 'Checking the Android SDK'; Require-Sdk
        Step 'Checking the release key'; Resolve-ReleaseSigning
        # The same AniList client ID check as app/build.gradle.kts: the ANILIST_CLIENT_ID variable, else the Gradle
        # property nagare.anilistClientId. CI releases have one built in, so a local release must too.
        $gradleHome = if ($env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME } else { Join-Path $UserHome '.gradle' }
        $clientId = @($env:ANILIST_CLIENT_ID, ${env:ORG_GRADLE_PROJECT_nagare.anilistClientId},
            (Get-Property (Join-Path $gradleHome 'gradle.properties') 'nagare.anilistClientId'),
            (Get-Property gradle.properties 'nagare.anilistClientId')) | Where-Object { "$_".Trim() } | Select-Object -First 1
        if (-not $clientId) {
            $how = if ($OnWindows) { "'setx ANILIST_CLIENT_ID <id>' and open a new window" } else { 'export ANILIST_CLIENT_ID=<id>' }
            Die "No AniList client ID would be built in (CI releases have one). Set it once with $how, or add the line nagare.anilistClientId=<id> to $(Join-Path $gradleHome 'gradle.properties'). Then run this again."
        }
    }

    function Push-Release([string]$tag) {
        Step "Pushing main and the tag $tag"
        Invoke-NativeLenient git push --atomic origin main $tag
        if ($LASTEXITCODE -ne 0) {
            Die "Pushing failed (see above). The release commit and tag $tag are only on this computer. Run 'Publish release' again to push and publish them, or drop them with: git tag -d $tag  then: git reset --keep HEAD~1"
        }
    }

    # Creates the GitHub Release of $tag with the APKs, or uploads them into it if it exists (replacing partial uploads).
    function Publish-GitHubRelease([string]$tag, [string]$ver, [string[]]$apks) {
        # Release notes: this version's CHANGELOG.md section, as the release workflow extracts it.
        $section = $false
        $body = @(foreach ($line in Get-Content CHANGELOG.md -Encoding UTF8) {
            if ($section) { if ($line -match '^## ') { break }; $line }
            elseif ($line -match "^## $([regex]::Escape($ver)) ") { $section = $true }
        })
        if (-not ($body -join '').Trim()) { $body = @("Nagare $ver") }
        $notes = Join-Path ([IO.Path]::GetTempPath()) "nagare-$ver-notes.md"
        [IO.File]::WriteAllText($notes, (($body -join "`n") + "`n"), (New-Object Text.UTF8Encoding $false))
        $ErrorActionPreference = 'Continue'
        if (Test-Native gh release view $tag) {
            Step "Uploading the APKs to the existing GitHub Release $tag"
            & gh release upload $tag @apks --clobber
        } else {
            Step "Publishing the GitHub Release $tag"
            & gh release create $tag @apks --verify-tag --title "Nagare $tag" --notes-file $notes
        }
        $code = $LASTEXITCODE
        $ErrorActionPreference = 'Stop'
        Remove-Item $notes -Force -ErrorAction SilentlyContinue
        if ($code -ne 0) {
            $files = ($apks | ForEach-Object { "`"$_`"" }) -join ' '
            Die "$tag is pushed, but uploading to its GitHub Release failed (see above). Run 'Publish release' again: it finishes $tag without making a new tag. By hand: gh release upload $tag $files --clobber  (if the release doesn't exist yet: gh release create $tag $files --verify-tag --title `"Nagare $tag`")"
        }
        Write-Host "`nPublished $tag with:" -ForegroundColor Green
        $apks | ForEach-Object { Write-Host "  $_" }
    }

    # An unfinished release from an earlier run: its [local-build] tag is at HEAD, and either not pushed (HEAD is one
    # commit ahead of GitHub's main) or pushed without a complete GitHub Release.
    if ($Local) {
        $tag = "v$current"
        $resume = ''
        $tagMessage = @(Invoke-Native git tag -l '--format=%(contents)' $tag) -join ' '
        $marked = $tagMessage -match '\[local-build\]'
        if ($marked -and (@(Invoke-Native git tag --points-at HEAD) -contains $tag)) {
            if ($remoteTags -notcontains $tag -and "$(Invoke-Native git rev-parse HEAD~1)".Trim() -eq $originMain) {
                $resume = 'push'; Note "$tag was made on this computer but isn't on GitHub yet (an earlier run stopped before pushing)."
            } elseif ($remoteTags -contains $tag -and $head -eq $originMain -and -not (Test-ReleaseComplete $tag)) {
                $resume = 'upload'; Note "$tag is on GitHub, but its GitHub Release is missing or has no APK (an earlier upload failed)."
            }
        }
        if ($resume) {
            $answer = if (Test-Interactive) { Read-Host "Finish publishing $tag now? (Y/n)" } else { 'y' }
            if ($answer -match '^[nN]') {
                if ($resume -eq 'push') { Die "Stopped. To drop the unpushed release instead: git tag -d $tag  then: git reset --keep HEAD~1" }
                $resume = ''
            }
        }
        if ($resume) {
            Test-LocalBuild
            $apks = Get-ReleaseApks $current
            if ($apks -match '-arm64-v8a-release\.apk$') {
                Write-Host "Using the APKs built earlier: $($apks -join ', ')"
            } else {
                Step "Building the signed release APKs of $tag here"
                Invoke-Self @('build', 'release', '-NoInstall')
                $apks = Get-ReleaseApks $current
                if ($ChildExit -ne 0 -or -not ($apks -match '-arm64-v8a-release\.apk$')) { Die 'The build failed (see above). Nothing was pushed or uploaded; run this again to retry.' }
            }
            if ($resume -eq 'push') { Push-Release $tag }
            Publish-GitHubRelease $tag $current $apks
            exit 0
        }
    }
    if ($head -ne $originMain) {
        Die "main here differs from GitHub's main (commits that aren't on GitHub, or it couldn't be updated; see above). Push your commits or run 'git pull --ff-only', then run this again."
    }

    # The version: gradle.properties' if it's newer than every tag, else a patch bump of the newest tag, or what was typed or passed. Existing tags are refused.
    function Get-NextFree([string]$ver) {
        while ($taken -contains "v$ver") { $p = [version]$ver; $ver = '{0}.{1}.{2}' -f $p.Major, $p.Minor, ($p.Build + 1) }
        return $ver
    }
    $newest = @($taken | ForEach-Object { $_ -replace '^v', '' } | Where-Object { $_ -match '^\d+\.\d+\.\d+$' } |
        ForEach-Object { [version]$_ } | Sort-Object) | Select-Object -Last 1
    # gradle.properties' version is ahead of the newest tag when PRs bumped it for the next release: suggest it as is.
    if ($current -match '^\d+\.\d+\.\d+$' -and (-not $newest -or [version]$current -gt $newest)) { $suggest = Get-NextFree $current }
    else { $suggest = Get-NextFree ('{0}.{1}.{2}' -f $newest.Major, $newest.Minor, ($newest.Build + 1)) }
    while ($true) {
        if (-not $Version) {
            if (-not (Test-Interactive)) { Die "Pass the version, e.g. scripts/run.ps1 publish $suggest" }
            $answer = Read-Host "Version to publish (now $current) [Enter = $suggest]"
            $Version = "$answer".Trim()
            if (-not $Version) { $Version = $suggest }
        }
        $problem = ''
        if ($Version -notmatch '^\d+\.\d+\.\d+$') { $problem = "Not a version number like 1.2.3: $Version" }
        elseif ($taken -contains "v$Version") { $suggest = Get-NextFree $Version; $problem = "Tag v$Version already exists; the next free version is $suggest." }
        if (-not $problem) { break }
        if ($fromArgument -or -not (Test-Interactive)) { Die $problem }
        Note $problem
        $Version = ''
    }
    $tag = "v$Version"
    $code = [int](Get-Property gradle.properties 'nagare.versionCode')

    if ($Local) {
        Test-LocalBuild
        if (Test-Interactive) {
            $fragments = @(Get-ChildItem changelog.d -Filter *.md -ErrorAction SilentlyContinue | Where-Object { $_.Name -ne 'README.md' }).Count
            Write-Host "`nReady to publish Nagare ${Version}:" -ForegroundColor Cyan
            Write-Host "  version  $current -> $Version (versionCode $code -> $($code + 1)); CHANGELOG.md gets $fragments changelog fragment(s)"
            Write-Host "  tag      $tag, marked [local-build] so GitHub Actions doesn't build it again"
            Write-Host "  build    the tests, then the signed release APK here with $env:NAGARE_KEYSTORE"
            Write-Host "  upload   $(Join-Path $Root "dist/nagare-$Version-arm64-v8a-release.apk") to a new GitHub Release $tag (notes from CHANGELOG.md)"
            Write-Host '  Nothing is pushed unless the tests and the build pass.'
            $answer = Read-Host 'Go ahead? (Y/n)'
            if ($answer -match '^[nN]') { Write-Host 'Nothing changed.'; exit 0 }
        }
    }

    $props = (Get-Content gradle.properties) -replace '^nagare.versionName=.*', "nagare.versionName=$Version" -replace '^nagare.versionCode=.*', "nagare.versionCode=$($code + 1)"
    # The tree was clean when this started, so a failed step puts these files back as they were in HEAD.
    function Invoke-ReleaseStep {
        $ErrorActionPreference = 'Continue'
        & $args[0] @($args | Select-Object -Skip 1)
        $code = $LASTEXITCODE
        if ($code -ne 0) {
            $failed = Split-Path -Leaf $args[0]
            & git reset -q HEAD -- gradle.properties CHANGELOG.md changelog.d
            & git checkout -q HEAD -- gradle.properties CHANGELOG.md changelog.d
            Die "$failed failed (exit code $code; see above). gradle.properties, CHANGELOG.md and changelog.d were put back; nothing was committed."
        }
    }
    Write-LfFile gradle.properties $props
    Invoke-ReleaseStep node scripts/changelog.js release $Version
    Invoke-ReleaseStep git add gradle.properties CHANGELOG.md changelog.d
    Invoke-ReleaseStep git commit -m "Release $Version"
    if (-not $Local) {
        Invoke-Native git tag -a $tag -m "Nagare $Version"
        # Atomic: the tag (which starts the release workflow) is only pushed together with main.
        Invoke-NativeLenient git push --atomic origin main $tag
        if ($LASTEXITCODE -ne 0) {
            Die "Pushing failed (see above). The release commit and tag $tag are only on this computer. Drop them with: git tag -d $tag  then: git reset --keep HEAD~1  and run this again."
        }
        Write-Host "Tagged $tag; the release workflow builds and publishes the APKs."
        exit 0
    }

    # The marker line tells .github/workflows/release.yml not to build or publish this tag.
    Invoke-Native git tag -a $tag -m "Nagare $Version" -m '[local-build]'
    function Undo-Release([string]$what) {
        Invoke-Native git tag -d $tag | Out-Null
        Invoke-Native git reset -q --keep HEAD~1
        Die "$what, so the release commit and tag $tag were undone. Nothing was pushed."
    }

    # The unit tests first, as the release workflow runs them.
    Step 'Running the tests'
    if (-not (Test-Gradle test)) { Undo-Release 'The tests failed' }
    Step 'Building signed release APKs here'
    Remove-Item "dist/nagare-$Version-*-release.apk" -Force -ErrorAction SilentlyContinue
    Invoke-Self @('build', 'release', '-NoInstall')
    $apks = Get-ReleaseApks $Version
    if ($ChildExit -ne 0 -or -not ($apks -match '-arm64-v8a-release\.apk$')) { Undo-Release 'The build failed (or made no arm64-v8a APK)' }
    Push-Release $tag
    Publish-GitHubRelease $tag $Version $apks
}

# --- Main ------------------------------------------------------------------------------------------------------

$command = if ($AllArgs.Count -gt 0) { "$($AllArgs[0])".ToLower() } else { '' }
$rest = @($AllArgs | Select-Object -Skip 1 | ForEach-Object { "$_" })
switch ($command) {
    'build' { Invoke-Build $rest }
    'rebuild' { Invoke-Rebuild }
    'test' { Invoke-Test $rest }
    'publish' { Invoke-Publish $rest }
    'send-apk' { Invoke-SendApk $rest }
    'setup-sdk' { Step 'Checking Java'; Require-Java; Step 'Setting up the Android SDK'; Install-AndroidSdk }
    'new-key' { Require-Java; New-ReleaseKey }
    'pull' { Update-FromGitHub }  # for the .cmd launchers, which re-run themselves afterwards
    default {
        Get-Content $PSCommandPath | Select-Object -Skip 2 | Where-Object { $_ -match '^#' } | Select-Object -First 23 | ForEach-Object { $_ -replace '^# ?', '' }
        if ($command -and $command -notin 'help', '-h', '--help', '/?') { Die "Unknown command '$command'." }
    }
}
exit 0
