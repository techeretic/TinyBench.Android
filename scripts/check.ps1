# Runs every check: build, unit tests, lint, the emulator tests split over all running emulators, and the permissions.
#   powershell -File scripts/check.ps1            add -Release to build the release app too
# Start emulators first: scripts/emulators.ps1. Phones are never used. If tests time out, use emulators that have
# just started: after a few days they get slow. Only some of them: -Only emulator-5560,emulator-5562
param([switch]$Release, [string]$Only)
. (Join-Path $PSScriptRoot 'env.ps1')
. (Join-Path $PSScriptRoot 'device.ps1')
Set-Location $Repo
$start = Get-Date; $bad = 0
function Took { '[{0}s]' -f [int]((Get-Date) - $start).TotalSeconds }
$devices = @(Get-Emulators | Where-Object { -not $Only -or $_ -in ($Only -split ",") })
if (-not $devices) { 'No emulator is running. Start some: scripts/emulators.ps1'; exit 1 }

& (Join-Path $PSScriptRoot "get-models.ps1")
if (-not (Invoke-Gradle ':app:assembleDebug', ':app:assembleDebugAndroidTest')) { 'BUILD FAILED'; exit 1 }
"$(Took) built"
$app = Get-Apk debug; $test = Get-Apk androidTest\debug
$count = $devices.Count
# Which parts are taken, as empty files: only one emulator can make each.
$taken = Join-Path $Repo 'app\build\parts'
if (Test-Path $taken) { Remove-Item $taken -Recurse -Force }
New-Item -ItemType Directory $taken | Out-Null
$parts = $count * 8
$jobs = 0..($count - 1) | ForEach-Object {
    Start-Job -ArgumentList $Adb, $devices[$_], $taken, $parts, $app, $test {
        param($adb, $device, $taken, $parts, $app, $test)
        # A build signed differently can't be replaced. This is an emulator, so nothing is lost.
        & $adb -s $device uninstall tools.tinybench.android | Out-Null
        & $adb -s $device install -r -t $app | Out-Null
        & $adb -s $device install -r -t $test | Out-Null
        # Each emulator takes the next part when it is free, so a slow one doesn't hold up the others.
        foreach ($part in 0..($parts - 1)) {
            try { [IO.File]::Open((Join-Path $taken $part), 'CreateNew').Close() } catch { continue }
            "PART $part"
            & $adb -s $device shell am instrument -w -r --no-window-animation -e numShards $parts -e shardIndex $part tools.tinybench.android.test/androidx.test.runner.AndroidJUnitRunner
        }
    }
}

$tasks = ':app:testDebugUnitTest', ':app:lintDebug'
if ($Release) { $tasks += ':app:assembleRelease' }
if (-not (Invoke-Gradle $tasks)) { $bad++ }
"$(Took) unit tests, lint$(if ($Release) { ', release' })"
Get-Content 'app\build\reports\lint-results-debug.txt' -ErrorAction SilentlyContinue | Where-Object { $_ -match 'Error:|Warning:|No issues' }
$units = 0; $broken = 0
foreach ($file in Get-ChildItem 'app\build\test-results' -Recurse -Filter 'TEST*.xml') {
    $x = [xml](Get-Content $file.FullName)
    $units += $x.SelectNodes('//testcase').Count
    foreach ($case in $x.SelectNodes('//testcase[failure]')) { $broken++; $case.name; ($case.failure.InnerText -split "`n")[0..6] -join "`n" }
}
"unit tests: $units ran, $broken failed"

$ran = 0
$all = (Get-ChildItem app\src\androidTest -Recurse -Filter *.kt | Select-String '^\s*@Test').Count
foreach ($i in 0..($count - 1)) {
    $r = (Receive-Job $jobs[$i] -Wait) -join "`n"
    $ok = [regex]::Matches($r, 'INSTRUMENTATION_STATUS_CODE: 0').Count
    $failed = [regex]::Matches($r, 'INSTRUMENTATION_STATUS_CODE: -[12]').Count
    $skipped = [regex]::Matches($r, 'INSTRUMENTATION_STATUS_CODE: -[34]').Count
    $ran += $ok + $failed; $bad += $failed + $skipped
    $end = ''
    $begun = [regex]::Matches($r, '(?m)^PART \d+').Count
    if ([regex]::Matches($r, 'INSTRUMENTATION_CODE: -1').Count -ne $begun) { $bad++; $end = ', DID NOT FINISH' }
    "$($devices[$i]): $ok passed, $failed failed, $skipped skipped, in $begun parts$end"
    foreach ($part in [regex]::Split($r, 'INSTRUMENTATION_STATUS_CODE: ')) {
        if ($part -match 'stack=([\s\S]{0,700})') { $stack = $matches[1]; [regex]::Match($part, 'test=(\w+)').Groups[1].Value; $stack }
    }
    if ($r -match 'shortMsg=.*') { $matches[0] }
}
$jobs | Remove-Job
"$(Took) emulators: $ran of $all tests ran"
if ($ran -ne $all) { $bad++ }

powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'check-permissions.ps1')
if ($LASTEXITCODE) { $bad++ }
"$(Took) $(if ($bad) { 'NOT OK' } else { 'ALL OK' })"
exit $bad
