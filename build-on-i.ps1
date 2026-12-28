[CmdletBinding()]
param(
    [string[]] $Tasks = @(':app-mirror:assembleDirect', ':app-mirror:assembleDebug', ':app-extend:assembleDebug'),
    [string] $BuildRoot = 'E:\Cache\ConnectScreen',
    [string] $JavaHome = '',
    [string] $SdkRoot = '',
    [string] $ProxyUrl = '',
    [switch] $PrepareOnly,
    [switch] $Offline
)

$ErrorActionPreference = 'Stop'
$BuildRoot = [IO.Path]::GetFullPath($BuildRoot)
if (-not (Test-Path -LiteralPath ([IO.Path]::GetPathRoot($BuildRoot)))) {
    throw "Build drive is unavailable: $BuildRoot"
}
$checkoutPrefix = $PSScriptRoot.TrimEnd('\') + '\'
$buildPrefix = $BuildRoot.TrimEnd('\') + '\'
if ($buildPrefix.StartsWith($checkoutPrefix, [StringComparison]::OrdinalIgnoreCase) -or
    $checkoutPrefix.StartsWith($buildPrefix, [StringComparison]::OrdinalIgnoreCase)) {
    throw 'The checkout and BuildRoot must be separate directories.'
}
if ($BuildRoot.StartsWith('C:\', [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Use a build directory outside C:.'
}

$environmentNames = @('CONNECT_SCREEN_BUILD_ROOT', 'GRADLE_USER_HOME', 'ANDROID_HOME',
    'ANDROID_SDK_ROOT', 'ANDROID_USER_HOME', 'ANDROID_EMULATOR_HOME', 'ANDROID_AVD_HOME',
    'TEMP', 'TMP', 'JAVA_HOME', 'JAVA_TOOL_OPTIONS', 'HTTP_PROXY', 'HTTPS_PROXY')
$savedEnvironment = @{}
foreach ($name in $environmentNames) {
    $savedEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
}

try {
    foreach ($directory in @('', 'gradle', 'android-user', 'avd', 'tmp', 'project-cache', 'logs', 'apk')) {
        New-Item -ItemType Directory -Force -Path (Join-Path $BuildRoot $directory) | Out-Null
    }
    $env:CONNECT_SCREEN_BUILD_ROOT = $BuildRoot
    $env:GRADLE_USER_HOME = Join-Path $BuildRoot 'gradle'
    $env:ANDROID_USER_HOME = Join-Path $BuildRoot 'android-user'
    $env:ANDROID_EMULATOR_HOME = $env:ANDROID_USER_HOME
    $env:ANDROID_AVD_HOME = Join-Path $BuildRoot 'avd'
    $env:TEMP = Join-Path $BuildRoot 'tmp'
    $env:TMP = $env:TEMP
    $env:JAVA_TOOL_OPTIONS = ($savedEnvironment['JAVA_TOOL_OPTIONS'] +
        ' -XX:-UsePerfData -Djava.io.tmpdir="' + $env:TEMP + '"').Trim()
    if ($ProxyUrl) {
        $proxy = [Uri]$ProxyUrl
        if ($proxy.Scheme -ne 'http' -or -not $proxy.Host -or $proxy.Port -le 0 -or $proxy.UserInfo) {
            throw 'ProxyUrl must be an HTTP proxy URL without credentials.'
        }
        $env:JAVA_TOOL_OPTIONS += ' -Dhttp.proxyHost=' + $proxy.Host + ' -Dhttp.proxyPort=' + $proxy.Port +
            ' -Dhttps.proxyHost=' + $proxy.Host + ' -Dhttps.proxyPort=' + $proxy.Port
        $env:HTTP_PROXY = $ProxyUrl
        $env:HTTPS_PROXY = $ProxyUrl
    }

    if (-not $JavaHome) {
        $javaCandidates = @($savedEnvironment['JAVA_HOME'],
            (Join-Path $BuildRoot 'jdk-21'),
            'C:\Program Files\Android\Android Studio\jbr',
            'C:\Program Files\Java\jdk-21',
            'C:\Program Files\Java\jdk-17')
        $JavaHome = $javaCandidates | Where-Object { $_ -and
            (Test-Path -LiteralPath (Join-Path $_ 'bin\javac.exe')) } | Select-Object -First 1
    }
    if (-not $JavaHome -or -not (Test-Path -LiteralPath (Join-Path $JavaHome 'bin\javac.exe'))) {
        throw 'JDK not found. Install JDK 17 or 21 and pass -JavaHome.'
    }
    $env:JAVA_HOME = $JavaHome
    if (-not $SdkRoot) {
        $SdkRoot = @( (Join-Path $BuildRoot 'android-sdk'), $savedEnvironment['ANDROID_HOME'],
            $savedEnvironment['ANDROID_SDK_ROOT']) |
            Where-Object { $_ -and (Test-Path -LiteralPath (Join-Path $_ 'platforms\android-35\android.jar')) } |
            Select-Object -First 1
        if (-not $SdkRoot) { throw 'Android SDK 35 not found. Pass -SdkRoot.' }
    }
    $SdkRoot = [IO.Path]::GetFullPath($SdkRoot)
    if ($SdkRoot.StartsWith('C:\', [StringComparison]::OrdinalIgnoreCase)) {
        throw 'Use an Android SDK outside C: to keep downloads off the system drive.'
    }
    $env:ANDROID_HOME = $SdkRoot
    $env:ANDROID_SDK_ROOT = $SdkRoot

    # Retain the existing debug signing identity without writing into the user profile.
    $debugKey = Join-Path $env:ANDROID_USER_HOME 'debug.keystore'
    $previousKey = Join-Path ([Environment]::GetFolderPath('UserProfile')) '.android\debug.keystore'
    if (-not (Test-Path -LiteralPath $debugKey) -and (Test-Path -LiteralPath $previousKey)) {
        Copy-Item -LiteralPath $previousKey -Destination $debugKey
    }

    $arguments = @('--no-daemon', '--console=plain', '--project-cache-dir',
        (Join-Path $BuildRoot 'project-cache'))
    if ($Offline) { $arguments += '--offline' }
    $arguments += $Tasks
    $logFile = Join-Path $BuildRoot ('logs\build-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.log')
    Write-Host "Build root: $BuildRoot"
    Write-Host "Android SDK: $SdkRoot"
    Write-Host "Gradle cache: $env:GRADLE_USER_HOME"
    Write-Host "Build log: $logFile"
    # Stage a disposable ASCII-path copy for Gradle. Never clean the source checkout.
    $sourceRoot = Join-Path $BuildRoot 'source'
    if ((Test-Path -LiteralPath $sourceRoot) -and
        ((Get-Item -LiteralPath $sourceRoot -Force).Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw 'Refusing to sync into a linked source directory.'
    }
    $ownerFile = Join-Path $BuildRoot '.source-owner'
    if (Test-Path -LiteralPath $ownerFile) {
        if ((Get-Content -LiteralPath $ownerFile -Raw).Trim() -ne $PSScriptRoot) {
            throw 'BuildRoot belongs to another checkout. Choose a separate BuildRoot.'
        }
    } elseif (Test-Path -LiteralPath $sourceRoot) {
        throw 'Refusing to replace an unowned source staging directory.'
    }
    Set-Content -LiteralPath $ownerFile -Value $PSScriptRoot -Encoding utf8
    & robocopy.exe $PSScriptRoot $sourceRoot /MIR /XJ /R:1 /W:1 /NFL /NDL /NJH /NJS /NP `
        /XD .git .gradle .gradle-cache .gradle-ide-runtime .tmp-javac-parse build .cxx `
        /XF *.apk *.zip local.properties | Out-Null
    if ($LASTEXITCODE -ge 8) { throw "Source staging failed (robocopy $LASTEXITCODE)." }
    # The extension's offline Shizuku installer is a source asset, not a previous build.
    $installer = 'app-extend\src\main\assets\moe.shizuku.privileged.api_1049.apk'
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot $installer) -Destination (Join-Path $sourceRoot $installer) -Force
    Write-Host "Staged source: $sourceRoot"
    if ($PrepareOnly) { return }
    Push-Location $sourceRoot
    try {
        & (Join-Path $sourceRoot 'gradlew.bat') @arguments 2>&1 | Tee-Object -FilePath $logFile
        if ($LASTEXITCODE -ne 0) { throw "Gradle failed (exit $LASTEXITCODE). See $logFile" }
    } finally { Pop-Location }

    if ($Tasks -contains ':app-mirror:assembleDirect' -or $Tasks -contains 'assembleDirect') {
        $direct = Join-Path $BuildRoot 'build\app-mirror\outputs\apk\direct\app-mirror-direct.apk'
        Copy-Item -LiteralPath $direct -Destination (Join-Path $BuildRoot 'apk') -Force
        Write-Host "APK: $direct"
    }
    foreach ($module in @('app-mirror', 'app-extend')) {
        $apk = Join-Path $BuildRoot "build\$module\outputs\apk\debug\$module-debug.apk"
        if ((Test-Path -LiteralPath $apk) -and
            ($Tasks -contains ":${module}:assembleDebug" -or $Tasks -contains 'assembleDebug')) {
            Copy-Item -LiteralPath $apk -Destination (Join-Path $BuildRoot 'apk') -Force
            Write-Host "APK: $apk"
        }
    }
} finally {
    foreach ($name in $environmentNames) {
        [Environment]::SetEnvironmentVariable($name, $savedEnvironment[$name], 'Process')
    }
}
