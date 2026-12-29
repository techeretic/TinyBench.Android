# Builds the signed bundle for Google Play. The build number is the number of commits, or -Number. See docs/RELEASE.md.
#   powershell -File scripts/bundle.ps1 -Key <file.properties> [-Number 41]
param([Parameter(Mandatory)][string]$Key, [int]$Number)
. (Join-Path $PSScriptRoot 'device.ps1')
if (-not (Test-Path $Key)) { throw "There is no $Key." }
if (-not $Number) { $Number = git -C $Repo rev-list --count HEAD }
$env:TINYBENCH_ANDROID_SIGNING = (Resolve-Path $Key).Path
$env:BUILD_NUMBER = $Number
if (-not (Invoke-Gradle ':app:bundleRelease')) { exit 1 }
$made = Join-Path $Repo 'app\build\outputs\bundle\release\app-release.aab'
& "$env:JAVA_HOME\bin\jarsigner.exe" -verify $made | Select-String 'jar verified|unsigned'
$to = Join-Path $Repo "app\build\outputs\TinyBench-$Number.aab"
Copy-Item $made $to -Force
"$to  $([int]((Get-Item $to).Length / 1MB)) MB"
