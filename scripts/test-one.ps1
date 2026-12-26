# Runs one class of emulator tests, or one test: powershell -File scripts/test-one.ps1 PdfTest#merges
param([Parameter(Mandatory)][string]$Class, [string]$Device)
. (Join-Path $PSScriptRoot 'device.ps1')
if ($Device) { Use-Device $Device }
if (-not $script:Device) { 'No emulator is running. Start some: scripts/emulators.ps1'; exit 1 }
& (Join-Path $PSScriptRoot "get-models.ps1")
if (-not (Invoke-Gradle ':app:assembleDebug', ':app:assembleDebugAndroidTest')) { exit 1 }
Invoke-Adb install -r -t (Get-Apk debug) | Select-Object -Last 1
Invoke-Adb install -r -t (Get-Apk androidTest\debug) | Select-Object -Last 1
$said = Invoke-Adb shell am instrument -w --no-window-animation -e class "$App.$Class" "$App.test/androidx.test.runner.AndroidJUnitRunner"
$said | Where-Object { $_ -notmatch '^\s+at (org.junit|java|android|androidx|kotlin|dalvik)' } | Select-Object -First 60
if (-not ($said -match '^OK ')) { exit 1 }
