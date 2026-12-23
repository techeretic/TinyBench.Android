# Builds the release app, signed with this PC's debug key as on the test phones, at app\build\outputs\TinyBench.apk.
#   powershell -File scripts/release.ps1 -Install <serial>
# Never uninstalls: if the key differs, the update fails and the app stays.
param([string]$Install)
. (Join-Path $PSScriptRoot 'device.ps1')
$key = "$env:USERPROFILE\.android\debug.keystore"
if (-not (Test-Path $key)) { throw 'This PC has no debug key. Copy it from the PC that signed the app on the phones.' }
if (-not (Invoke-Gradle ':app:assembleRelease')) { exit 1 }
$tools = Get-ChildItem "$env:ANDROID_HOME\build-tools" -Directory | Sort-Object { [version]$_.Name } | Select-Object -Last 1
$apk = Join-Path $Repo 'app\build\outputs\TinyBench.apk'
& "$($tools.FullName)\apksigner.bat" sign --ks $key --ks-pass pass:android --out $apk (Get-Apk release)
if ($LASTEXITCODE) { exit 1 }
$apk
if ($Install) { Use-Device $Install; Invoke-Adb install -r $apk | Select-Object -Last 1 }
