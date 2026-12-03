# Shared helpers for the Windows scripts. Dot-sourced, not run.
# Start the scripts by double-clicking the four .cmd files next to them ("Build Nagare.cmd" etc.); those run them
# with Windows PowerShell 5.1 and bypass the execution policy for that run only. Works with PowerShell 7 too.
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'  # Windows PowerShell's progress bar makes Invoke-WebRequest very slow
try { [Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12 } catch { }
$Root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
Set-Location $Root

$AppId = 'io.github.cyberowl7.nagare'
$PlatformPackage = 'platforms/android-37.2'
$BuildToolsPackage = 'build-tools/37.0.0'
# Pinned classic command-line tools, used only when the current ones can't install the SDK packages.
$ClassicToolsUrl = 'https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip'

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

# Like Invoke-Native, but returns $true/$false instead of stopping, and discards all output.
function Test-Native {
    $exe = $args[0]
    $rest = @($args | Select-Object -Skip 1)
    $ErrorActionPreference = 'Continue'
    & $exe @rest *> $null
    return $LASTEXITCODE -eq 0
}

# Runs another script of this folder in a separate PowerShell, so its failure (Die exits) comes back here; its exit
# code goes to $ChildExit. Called as a statement, not captured, so its output and questions reach the console. The
# child inherits this run's settings (JAVA_HOME, the NAGARE_* key variables) and doesn't pull from GitHub again.
function Invoke-Child([string]$file, [string[]]$fileArgs = @()) {
    $env:NAGARE_PULLED = '1'
    $ErrorActionPreference = 'Continue'
    & (Get-Process -Id $PID).Path -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot $file) @fileArgs
    $script:ChildExit = $LASTEXITCODE
    Remove-Item Env:NAGARE_PULLED -ErrorAction SilentlyContinue
}

function Read-Secret([string]$prompt) {
    $secure = Read-Host $prompt -AsSecureString
    $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
    try { return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr) } finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr) }
}

# --- Java ------------------------------------------------------------------------------------------------------

function Get-JavaMajor([string]$java) {
    $ErrorActionPreference = 'Continue'
    $line = & $java -version 2>&1 | ForEach-Object { "$_" } | Select-Object -First 1
    if ($line -match 'version "1\.(\d+)') { return [int]$Matches[1] }
    if ($line -match 'version "(\d+)') { return [int]$Matches[1] }
    return 0
}

# A JDK 17+ in the usual install folders (newest first), or the one that comes with Android Studio.
function Find-JdkHome {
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

# Makes sure Gradle gets a JDK 17+: JAVA_HOME or PATH if they have one, else an installed JDK or Android Studio's,
# else Temurin 21 installed with winget. Only this run's JAVA_HOME is changed, never the system settings.
function Require-Java {
    if ($env:JAVA_HOME) {
        $java = Join-Path $env:JAVA_HOME 'bin\java.exe'
        if ((Test-Path $java) -and (Get-JavaMajor $java) -ge 17) { return }
        Note "JAVA_HOME ($env:JAVA_HOME) is not a JDK 17 or newer; looking for one to use for this run."
    } else {
        $cmd = Get-Command java -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($cmd -and (Get-JavaMajor $cmd.Source) -ge 17) { return }
    }
    $jdk = Find-JdkHome
    if (-not $jdk -and (Test-Interactive) -and (Get-Command winget -ErrorAction SilentlyContinue)) {
        Write-Host 'No JDK 17+ found. Installing Temurin JDK 21 with winget...'
        $ErrorActionPreference = 'Continue'
        & winget install --id EclipseAdoptium.Temurin.21.JDK -e --accept-package-agreements --accept-source-agreements
        $ErrorActionPreference = 'Stop'
        $jdk = Find-JdkHome
    }
    if (-not $jdk) { Die 'Java 17+ is required. Install a JDK (e.g. Temurin 21 from adoptium.net), then run this again.' }
    $env:JAVA_HOME = $jdk
    Write-Host "Using the JDK in $jdk"
}

function Get-JdkTool([string]$name) {
    if ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME\bin\$name.exe")) { return "$env:JAVA_HOME\bin\$name.exe" }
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
        @{ Name = 'platform-tools'; Check = 'platform-tools\adb.exe' },
        @{ Name = $PlatformPackage; Check = ($PlatformPackage -replace '/', '\') + '\android.jar' },
        @{ Name = $BuildToolsPackage; Check = ($BuildToolsPackage -replace '/', '\') + '\source.properties' }
    )
}

function Get-MissingSdkPackages([string]$sdk) {
    return @(Get-SdkPackages | Where-Object { -not (Test-Path (Join-Path $sdk $_.Check)) } | ForEach-Object { $_.Name })
}

function Test-SdkLicense([string]$sdk) { return Test-Path (Join-Path $sdk 'licenses\android-sdk-license') }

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
# already there. Uses ANDROID_HOME, else sdk.dir from local.properties, else %LOCALAPPDATA%\Android\Sdk (Android
# Studio's default).
function Install-AndroidSdk {
    $sdk = Get-SdkDir
    if (-not $sdk) { $sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
    New-Item -ItemType Directory -Force $sdk | Out-Null
    $bin = Join-Path $sdk 'cmdline-tools\latest\bin'
    if (-not (Test-Path $bin)) {
        Write-Host "Downloading the Android command-line tools into $sdk ..."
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

    $all = @(Get-SdkPackages | ForEach-Object { $_.Name })
    if ((Get-MissingSdkPackages $sdk).Count -eq 0 -and (Test-SdkLicense $sdk)) {
        Write-Host "SDK packages are installed: $($all -join ', ')"
    } else {
        Write-Host 'Installing SDK packages and accepting their licenses (the first time is a big download)...'
        # Newer command-line tools replace sdkmanager with the "android" CLI ("android sdk install"); sdkmanager is
        # then only a deprecated wrapper. Use the new CLI when it is there.
        $cli = @('android.exe', 'android.bat', 'android.cmd') | ForEach-Object { Join-Path $bin $_ } | Where-Object { Test-Path $_ } | Select-Object -First 1
        if ($cli) { Install-WithAndroidCli $cli $sdk $all }
        elseif (Test-Path "$bin\sdkmanager.bat") { Install-WithSdkManager "$bin\sdkmanager.bat" $sdk $all }

        # Last resort: the classic command-line tools in a folder of their own (outside the SDK, so Android Studio's
        # copy is left alone), driving the same SDK with --sdk_root.
        if ((Get-MissingSdkPackages $sdk).Count -gt 0 -or -not (Test-SdkLicense $sdk)) {
            $classicDir = Join-Path $env:LOCALAPPDATA 'Nagare\cmdline-tools-classic'
            $classic = Join-Path $classicDir 'cmdline-tools\bin\sdkmanager.bat'
            if (-not (Test-Path $classic)) {
                Write-Host 'Getting the classic sdkmanager to finish the install...'
                $zip = Join-Path ([IO.Path]::GetTempPath()) 'nagare-cmdline-tools-classic.zip'
                Invoke-WebRequest -UseBasicParsing $ClassicToolsUrl -OutFile $zip
                if (Test-Path $classicDir) { Remove-Item $classicDir -Recurse -Force }
                Expand-Archive $zip -DestinationPath $classicDir -Force
                Remove-Item $zip -Force
            }
            Install-WithSdkManager $classic $sdk $all
        }

        $missing = Get-MissingSdkPackages $sdk
        if ($missing.Count -gt 0) {
            Die "These Android SDK packages are still missing in ${sdk}: $($missing -join ', '). Install them in Android Studio > Settings > Languages & Frameworks > Android SDK, then run this again."
        }
        if (-not (Test-SdkLicense $sdk)) { Note "No accepted SDK license found in $sdk\licenses. If Gradle complains about licenses, accept them once in Android Studio's SDK Manager." }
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

# Build scripts call this first, so they always build the latest pull: gets the checked-out branch's newest commits
# from GitHub (fast-forward only) and, if that changed anything, runs $Script again with $ScriptArgs so its new version
# is used (the .cmd files call this without $Script and re-run themselves). Skips quietly without git, outside a git
# checkout or on a detached HEAD. If the pull fails (offline, local commits, uncommitted changes in the way), it warns
# and builds the local copy; it never stashes, resets or discards anything.
function Update-FromGitHub([string]$Script, [object[]]$ScriptArgs = @()) {
    # NAGARE_PULLED is set by the .cmd launchers and for the restarted run below. Scripts called from this one in the
    # same process see $NagarePulled instead, which ends with the script (an env var would stay set in the console).
    if ($env:NAGARE_PULLED -or (Get-Variable NagarePulled -ValueOnly -ErrorAction SilentlyContinue)) { return }
    $script:NagarePulled = $true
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
    if ($Script) {
        Write-Host 'Restarting with the new scripts.'
        $env:NAGARE_PULLED = '1'
        & (Get-Process -Id $PID).Path -NoProfile -ExecutionPolicy Bypass -File $Script @ScriptArgs
        $code = $LASTEXITCODE
        Remove-Item Env:NAGARE_PULLED -ErrorAction SilentlyContinue
        exit $code
    }
}

function Invoke-Gradle {
    $gradlew = Join-Path $Root 'gradlew.bat'
    if (-not (Test-Path $gradlew)) { Die "gradlew.bat not found in $Root" }
    Invoke-Native $gradlew --console=plain @args
}

function Get-Version { return Get-Property gradle.properties 'nagare.versionName' }

# Copies the APKs to dist\ as nagare-<version>-<abi>-<variant>.apk.
function Copy-ToDist([string]$variant) {
    New-Item -ItemType Directory -Force dist | Out-Null
    $version = Get-Version
    Get-ChildItem "app\build\outputs\apk\$variant\*.apk" | ForEach-Object {
        $name = $_.Name -replace '^app-', "nagare-$version-" -replace '-unsigned', ''
        Copy-Item $_.FullName (Join-Path dist $name) -Force
    }
    $id = Get-ChildItem -Recurse "app\build\generated\source\buildConfig\$variant" -Filter BuildConfig.java -ErrorAction SilentlyContinue |
        Select-String -Pattern 'BUILD_ID = "([^"]*)"' | Select-Object -First 1 | ForEach-Object { $_.Matches[0].Groups[1].Value }
    if (-not $id) { $id = 'unknown' }
    Write-Host "`nNagare $version (build $id), $variant APK:"
    Get-ChildItem "dist\nagare-$version-*-$variant.apk" | ForEach-Object { Write-Host "  $($_.FullName)" -ForegroundColor Green }
}

# --- Release key -----------------------------------------------------------------------------------------------

$KeyDir = Join-Path ([Environment]::GetFolderPath('UserProfile')) '.android'
$DefaultKeystore = Join-Path $KeyDir 'nagare-release.jks'
$PasswordFile = Join-Path $KeyDir 'nagare-release.password.txt'  # outside the repository; never committed

# Finds the release key and its passwords, checks that they open it, and passes them to Gradle through the
# NAGARE_* environment variables of this run. The key defaults to %USERPROFILE%\.android\nagare-release.jks; without
# it, New-ReleaseKey offers to create one. The NAGARE_KEYSTORE, NAGARE_KEYSTORE_PASSWORD, NAGARE_KEY_ALIAS and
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
        if ($save -match '^[yY]') { Set-Content -Path $PasswordFile -Value $password -NoNewline; Write-Host 'Saved.' }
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
            if ($save -notmatch '^[nN]') { Set-Content -Path $PasswordFile -Value $password -NoNewline; Write-Host 'Saved.' }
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
    Note "No release key found at $DefaultKeystore."
    Write-Host 'Release builds must be signed with the same key every time: phones only install an update signed with'
    Write-Host 'the key of the version they have. If you have the key somewhere (a backup, another PC), answer N and copy'
    Write-Host "nagare-release.jks and nagare-release.password.txt into $KeyDir instead."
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
    Set-Content -Path $PasswordFile -Value $password -NoNewline
    Write-Host "`nNew release key created: $DefaultKeystore" -ForegroundColor Green
    Write-Host "Its password is in $PasswordFile."
    Note 'BACK UP BOTH FILES NOW (cloud drive + USB stick). If the key is lost, installed apps can never be updated.'
    Write-Host 'Releases built by GitHub Actions (scripts/release.sh without --local) need it as repository secrets too:'
    Write-Host '  NAGARE_KEYSTORE_BASE64 = the .jks as base64 (PowerShell: [Convert]::ToBase64String([IO.File]::ReadAllBytes("<the .jks>")))'
    Write-Host '  NAGARE_KEYSTORE_PASSWORD and NAGARE_KEY_PASSWORD = the password file''s text; NAGARE_KEY_ALIAS = nagare'
}

# --- GitHub CLI ------------------------------------------------------------------------------------------------

# Makes sure the GitHub CLI (gh) is installed and logged in: offers to install it with winget and runs gh auth login.
function Require-Gh {
    if (-not (Get-Command gh -ErrorAction SilentlyContinue) -and (Test-Interactive) -and (Get-Command winget -ErrorAction SilentlyContinue)) {
        $answer = Read-Host 'The GitHub CLI (gh) is needed to publish. Install it now with winget? (Y/n)'
        if ($answer -notmatch '^[nN]') {
            $ErrorActionPreference = 'Continue'
            & winget install --id GitHub.cli -e --accept-package-agreements --accept-source-agreements
            $ErrorActionPreference = 'Stop'
            # winget updates the PATH of new windows only; add it to this one's.
            $env:Path += ';' + [Environment]::GetEnvironmentVariable('Path', 'Machine') + ';' + [Environment]::GetEnvironmentVariable('Path', 'User')
        }
    }
    if (-not (Get-Command gh -ErrorAction SilentlyContinue)) { Die "The GitHub CLI (gh) is needed to publish. Install it with 'winget install GitHub.cli', then run this again." }
    if (-not (Test-Native gh auth status)) {
        if (Test-Interactive) {
            Note 'The GitHub CLI is not logged in to GitHub yet. Logging in now (Enter takes its suggested answers):'
            $ErrorActionPreference = 'Continue'
            & gh auth login
            $ErrorActionPreference = 'Stop'
        }
        if (-not (Test-Native gh auth status)) { Die "The GitHub CLI isn't logged in. Run 'gh auth login', then run this again." }
    }
}

# --- Phone -----------------------------------------------------------------------------------------------------

function Find-Adb {
    $cmd = Get-Command adb -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($cmd) { return $cmd.Source }
    $sdk = Get-SdkDir
    if ($sdk -and (Test-Path "$sdk\platform-tools\adb.exe")) { return "$sdk\platform-tools\adb.exe" }
    return $null
}

function Test-PhoneConnected([string]$adb) {
    if (-not $adb) { return $false }
    $ErrorActionPreference = 'Continue'
    return [bool](& $adb devices 2>$null | Select-Object -Skip 1 | Where-Object { "$_" -match "`tdevice$" })
}

# Newest arm64-v8a APK in dist\ (the only one built), optionally of one variant.
function Find-Apk([string]$variant = '*') {
    return Get-ChildItem "dist\nagare-*-arm64-v8a-$variant.apk" -ErrorAction SilentlyContinue | Sort-Object LastWriteTime -Descending | Select-Object -First 1
}

# Serves an APK on the local network until the phone has downloaded it (scripts\serve-apk.js).
function Send-ApkOverWifi($apk) {
    if (-not (Get-Command node -ErrorAction SilentlyContinue)) {
        Note 'Sending over Wi-Fi needs Node.js. Install Node LTS from nodejs.org, or copy the APK to the phone yourself:'
        Start-Process explorer.exe "/select,`"$($apk.FullName)`""
        return
    }
    if ($apk.Name -match '-debug\.apk$') { Note 'This is a DEBUG build. It installs as a second Nagare app next to the release one, not over it.' }
    Invoke-Native node (Join-Path $PSScriptRoot 'serve-apk.js') $apk.FullName
}

# After a build: installs the APK over USB and opens the app. Without a phone on USB debugging,
# offers to send the APK over Wi-Fi instead, or shows it in Explorer.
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
            $ErrorActionPreference = 'Continue'
            & $adb shell am start -n "$package/$AppId.MainActivity" *> $null
            $ErrorActionPreference = 'Stop'
            Write-Host 'Installed and opened on the phone.' -ForegroundColor Green
        }
        return
    }
    $apk = Find-Apk $variant
    Write-Host "`nNo phone connected over USB debugging."
    $send = Read-Host 'Send the APK to the phone over Wi-Fi instead (no debugging needed)? (Y/n)'
    if ($send -match '^[nN]') { Start-Process explorer.exe "/select,`"$($apk.FullName)`"" }
    else { Send-ApkOverWifi $apk }
}
