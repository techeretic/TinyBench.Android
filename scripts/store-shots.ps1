# Takes the screenshots for Google Play, in every language, on emulators: they are split over all that are named.
#   powershell -File scripts/store-shots.ps1 -To <folder> -On emulator-5570,emulator-5572 [-Only json]
# Then scripts/make-store.ps1 puts them in their frames.
param([Parameter(Mandatory)][string]$To, [Parameter(Mandatory)][string]$On, [string]$Only)
. (Join-Path $PSScriptRoot 'device.ps1')
$emulators = $On -split ',' | Where-Object { $_ -like 'emulator-*' }
if (-not $emulators) { throw 'Name one or more emulators.' }
$from = Join-Path $Repo 'store\StoreShots.kt'
$there = Join-Path $Repo 'app\src\androidTest\java\tools\tinybench\android\StoreShots.kt'
Copy-Item $from $there
try { $worked = Invoke-Gradle ':app:assembleDebug', ':app:assembleDebugAndroidTest' } finally { Remove-Item $there }
if (-not $worked) { exit 1 }
$names = if ($Only) { @($Only) } else { 'home', 'pdf', 'redact', 'organize', 'details', 'collage', 'qr', 'json' }
$languages = 'en-US', 'de-DE', 'es-ES', 'fr-FR', 'pt-BR'
$jobs = for ($i = 0; $i -lt @($emulators).Count; $i++) {
    $mine = @(for ($j = $i; $j -lt $languages.Count; $j += @($emulators).Count) { $languages[$j] })
    Start-Job -ArgumentList $Adb, $App, @($emulators)[$i], $mine, $names, $To, $Only, (Get-Apk debug), (Get-Apk androidTest\debug) {
        param($adb, $app, $serial, $languages, $names, $to, $only, $apk, $test)
        function Demo { & $adb -s $serial shell am broadcast -a com.android.systemui.demo @args | Out-Null }
        & $adb -s $serial install -r -t $apk | Out-Null; & $adb -s $serial install -r -t $test | Out-Null
        & $adb -s $serial shell settings put global sysui_demo_allowed 1
        Demo -e command enter; Demo -e command clock -e hhmm 0900; Demo -e command notifications -e visible false
        Demo -e command battery -e level 100 -e plugged false; Demo -e command network -e wifi show -e level 4 -e fully true; Demo -e command network -e mobile hide
        foreach ($language in $languages) {
            # The app has no regions, except for Brazil.
            $tag = if ($language -in 'en-US', 'pt-BR') { $language } else { $language.Substring(0, 2) }
            $more = if ($only) { '-e', 'only', $only } else { @() }
            $said = & $adb -s $serial shell am instrument -w --no-window-animation -e language $tag @more -e class "$app.StoreShots" "$app.test/androidx.test.runner.AndroidJUnitRunner"
            "${language}: $(($said | Where-Object { $_ -match '^OK|Error|Exception|FAIL' } | Select-Object -First 3) -join ' / ')"
            New-Item -ItemType Directory -Force "$to\$language" | Out-Null
            foreach ($name in $names) {
                & $adb -s $serial shell "run-as $app cat cache/store/$name.png > /data/local/tmp/$name.png"
                & $adb -s $serial pull "/data/local/tmp/$name.png" "$to\$language\$name.png" 2>$null | Out-Null
                & $adb -s $serial shell rm "/data/local/tmp/$name.png"
            }
        }
        Demo -e command exit
    }
}
$jobs | Receive-Job -Wait -AutoRemoveJob
