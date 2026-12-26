# Saves the README's pictures from docs/art/art.html, with Edge. The screenshots in docs/images come from an emulator.
$repo = Split-Path $PSScriptRoot
$edge = @("${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe", "$env:ProgramFiles\Microsoft\Edge\Application\msedge.exe") | Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $edge) { Write-Error 'Microsoft Edge is needed.'; exit 1 }
$page = ([Uri]"$repo\docs\art\art.html").AbsoluteUri
$profile_ = Join-Path $env:LOCALAPPDATA 'Temp\tinybench-art'
# Name, height, and how many pixels for each one. GitHub wants a social card of 1280 x 640, below 1 MB.
foreach ($art in @(@('hero', 600, 2), @('social', 640, 1), @('tools', 1254, 2), @('screens', 660, 2), @('badges', 92, 2))) {
    $name, $height, $scale = $art
    $to = "$repo\docs\images\$name.png"
    if (Test-Path $to) { Remove-Item $to }
    $words = '--headless=new', '--disable-gpu', '--hide-scrollbars', '--no-first-run', '--allow-file-access-from-files', "--user-data-dir=`"$profile_`"",
        "--force-device-scale-factor=$scale", "--window-size=1280,$height", "--screenshot=`"$to`"", "$page#$name"
    Start-Process $edge $words -Wait -WindowStyle Hidden
    if (-not (Test-Path $to)) { Write-Error "$name was not saved."; exit 1 }
    "$name.png: $([int]((Get-Item $to).Length / 1KB)) kB"
}
