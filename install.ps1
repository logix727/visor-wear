<#
.SYNOPSIS
  One-command install of Visor Wear on your phone and watch.

.DESCRIPTION
  Installs the phone app on the USB/wireless-connected phone and the watch app on the watch.
  By default it downloads the latest GitHub Release; use -Local to install your own debug build.
  If the watch isn't connected yet, it walks you through pairing (Wireless debugging on the watch).

.EXAMPLE
  .\install.ps1            # latest release
  .\install.ps1 -Local     # build + install debug APKs from this checkout
#>
param(
    [switch]$Local,
    [string]$Repo = "logix727/visor-wear"
)
$ErrorActionPreference = "Stop"

function Get-AdbDevices {
    adb devices -l | Select-Object -Skip 1 | Where-Object { $_ -match "\sdevice\s" } | ForEach-Object {
        $serial = ($_ -split "\s+")[0]
        [pscustomobject]@{ Serial = $serial; Watch = ($_ -match "watch|kenari|Pixel_Watch") }
    }
}

if (-not (Get-Command adb -ErrorAction SilentlyContinue)) {
    throw "adb not found. Install Android platform-tools and add it to PATH."
}

# 1. Get the APKs
$work = Join-Path $env:TEMP "visor-wear-install"
New-Item -ItemType Directory -Force $work | Out-Null
if ($Local) {
    # The watch links Visor's connection code from the external/visor submodule.
    git -C $PSScriptRoot submodule update --init --recursive
    $visorProps = Join-Path $PSScriptRoot "external\visor\local.properties"
    $ourProps = Join-Path $PSScriptRoot "local.properties"
    if ((Test-Path $ourProps) -and -not (Test-Path $visorProps)) {
        Get-Content $ourProps | Where-Object { $_ -like "sdk.dir=*" } | Set-Content $visorProps
    }
    & "$PSScriptRoot\gradlew.bat" :phone:assembleDebug :wear:assembleDebug
    $phoneApk = "$PSScriptRoot\phone\build\outputs\apk\debug\phone-debug.apk"
    $watchApk = "$PSScriptRoot\wear\build\outputs\apk\debug\wear-debug.apk"
} else {
    Write-Host "Downloading latest release of $Repo..."
    $rel = Invoke-RestMethod "https://api.github.com/repos/$Repo/releases/latest"
    $phoneAsset = $rel.assets | Where-Object name -like "*phone*.apk" | Select-Object -First 1
    $watchAsset = $rel.assets | Where-Object name -like "*watch*.apk" | Select-Object -First 1
    if (-not $phoneAsset -or -not $watchAsset) { throw "Release $($rel.tag_name) has no phone/watch APKs." }
    $phoneApk = Join-Path $work $phoneAsset.name
    $watchApk = Join-Path $work $watchAsset.name
    Invoke-WebRequest $phoneAsset.browser_download_url -OutFile $phoneApk
    Invoke-WebRequest $watchAsset.browser_download_url -OutFile $watchApk
}

# 2. Make sure the watch is connected
$devices = @(Get-AdbDevices)
if (-not ($devices | Where-Object Watch)) {
    Write-Host ""
    Write-Host "Watch not connected. On the watch:" -ForegroundColor Yellow
    Write-Host "  Settings > System > About > Versions > tap Build number 7 times"
    Write-Host "  Settings > Developer options > ADB debugging ON, Wireless debugging ON"
    Write-Host "  Wireless debugging > Pair new device (watch and PC on the same Wi-Fi)"
    $pair = Read-Host "Pairing IP:port shown on the watch"
    $code = Read-Host "6-digit pairing code"
    adb pair $pair $code
    $connect = Read-Host "IP:port on the main Wireless debugging screen"
    adb connect $connect
    $devices = @(Get-AdbDevices)
}

$phone = $devices | Where-Object { -not $_.Watch } | Select-Object -First 1
$watch = $devices | Where-Object Watch | Select-Object -First 1
if (-not $phone) { throw "Phone not found. Plug it in with USB debugging on." }
if (-not $watch) { throw "Watch still not connected." }

# 3. Install (an app signed with a different key must be removed first)
foreach ($t in @(@{ Dev = $phone.Serial; Apk = $phoneApk; Name = "phone" }, @{ Dev = $watch.Serial; Apk = $watchApk; Name = "watch" })) {
    Write-Host "Installing on $($t.Name)..."
    $out = adb -s $t.Dev install -r $t.Apk 2>&1 | Out-String
    if ($out -match "INSTALL_FAILED_UPDATE_INCOMPATIBLE") {
        Write-Host "  Different signing key - reinstalling (app settings on this device are reset)."
        adb -s $t.Dev uninstall com.logix727.visorwear | Out-Null
        $out = adb -s $t.Dev install $t.Apk 2>&1 | Out-String
    }
    if ($out -notmatch "Success") { throw "Install on $($t.Name) failed: $out" }
}

adb -s $phone.Serial shell am start -n com.logix727.visorwear/.phone.PhoneMainActivity | Out-Null
adb -s $watch.Serial shell am start -n com.logix727.visorwear/.wear.WearMainActivity | Out-Null
Write-Host ""
Write-Host "Done. On the phone, tap 'Set up' and follow the checklist." -ForegroundColor Green
