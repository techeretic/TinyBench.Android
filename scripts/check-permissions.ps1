# Fails if the built app asks Android for anything. Build it first: gradlew assembleDebug
. (Join-Path $PSScriptRoot 'env.ps1')
$apk = Join-Path (Split-Path $PSScriptRoot -Parent) 'app\build\outputs\apk\debug\app-debug.apk'
$tool = Get-ChildItem "$env:ANDROID_HOME\build-tools" -Directory | Sort-Object Name | Select-Object -Last 1
$asked = & "$($tool.FullName)\aapt2.exe" dump permissions $apk
if ($LASTEXITCODE) { throw 'Build the app first.' }
# AndroidX adds this one of the app's own, to keep other apps away from its receivers.
$extra = $asked | Where-Object { $_ -like 'uses-permission*' -and $_ -notlike '*DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION*' }
if ($extra) { $extra; Write-Error 'The app must not ask for permissions.'; exit 1 }
'No permissions, so no network.'
