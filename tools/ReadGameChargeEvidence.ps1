param([Parameter(Mandatory=$true)][string]$Adb, [switch]$RootLogs)
$ErrorActionPreference = 'Stop'
$exe = (Resolve-Path -LiteralPath $Adb).Path
function Read-Device([string[]]$ArgsList) {
    $lines = & $exe @ArgsList
    if ($LASTEXITCODE -ne 0) { throw "ADB command failed: $ArgsList" }
    return $lines
}
Read-Device @('get-state')
'Captured at: ' + (Get-Date -Format o)
'OriginOS direct-charge setting (UI state, not a power-path measurement):'
Read-Device @('shell','settings','get','secure','settings_battery_charge_director')
Read-Device @('shell','dumpsys','window') | Select-String 'mCurrentFocus='
Read-Device @('shell','dumpsys','battery') | Select-String '^  (AC powered|USB powered|Wireless powered|health|level):'
Read-Device @('shell','dumpsys','thermalservice') | Select-String 'Thermal Status:'
Read-Device @('shell','dumpsys','package','io.github.ykl03.iqoo_motion') | Select-String '^    (versionCode|versionName)='
if ($RootLogs) {
    Read-Device @('shell', "su -c 'logcat -d -s IqoouiDirectCharge:I'") | Select-Object -Last 25
} else {
    Read-Device @('logcat','-d','-s','IqoouiDirectCharge:I','*:S') | Select-Object -Last 25
}
