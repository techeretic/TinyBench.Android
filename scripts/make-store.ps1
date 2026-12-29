# Puts the screenshots of scripts/store-shots.ps1 in their frames, and makes the banners and the icon for Google Play, with Edge.
#   powershell -File scripts/make-store.ps1 -Shots <folder> -To <folder>
param([Parameter(Mandatory)][string]$Shots, [Parameter(Mandatory)][string]$To)
$repo = Split-Path $PSScriptRoot
$edge = @("${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe", "$env:ProgramFiles\Microsoft\Edge\Application\msedge.exe") | Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $edge) { Write-Error 'Microsoft Edge is needed.'; exit 1 }
Add-Type -AssemblyName System.Drawing
$page = ([Uri]"$repo\store\art.html").AbsoluteUri + '?shots=' + ([Uri](Resolve-Path $Shots).Path).AbsoluteUri
$languages = Get-ChildItem $Shots -Directory | ForEach-Object Name
$names = 'home', 'pdf', 'redact', 'organize', 'details', 'collage', 'qr', 'json'
New-Item -ItemType Directory -Force $To | Out-Null
$To = (Resolve-Path $To).Path
$work = Join-Path $env:TEMP "tinybench-store-$PID"
New-Item -ItemType Directory $work | Out-Null
function Start-Picture($what, $width, $height, $file, $number) {
    Start-Process $edge -PassThru -WindowStyle Hidden ('--headless=new', '--disable-gpu', '--hide-scrollbars', '--no-first-run', '--allow-file-access-from-files', '--virtual-time-budget=4000',
        "--user-data-dir=`"$work\$number`"", "--window-size=$width,$height", "--screenshot=`"$file`"", "`"$page#$what`"")
}
$number = 0
$running = @(Start-Picture 'icon' 512 512 "$To\icon-512.png" ($number++))
foreach ($language in $languages) {
    New-Item -ItemType Directory -Force "$To\$language" | Out-Null
    $running += Start-Picture "$language/shots" (1080 * $names.Count) 1920 "$work\$language.png" ($number++)
    $running += Start-Picture "$language/banner" 1024 500 "$To\$language\banner-1024x500.png" ($number++)
}
$running | Wait-Process -Timeout 40
if ($missing = $languages | Where-Object { -not (Test-Path "$work\$_.png") }) { Write-Error "Edge saved nothing for: $missing"; exit 1 }
foreach ($language in $languages) {
    $all = [Drawing.Image]::FromFile("$work\$language.png")
    for ($i = 0; $i -lt $names.Count; $i++) {
        # Google Play takes no see-through pictures.
        $one = New-Object Drawing.Bitmap 1080, 1920, ([Drawing.Imaging.PixelFormat]::Format24bppRgb)
        $g = [Drawing.Graphics]::FromImage($one)
        $g.DrawImage($all, (New-Object Drawing.Rectangle 0, 0, 1080, 1920), (New-Object Drawing.Rectangle ($i * 1080), 0, 1080, 1920), 'Pixel')
        $one.Save("$To\$language\phone-$($i + 1)-$($names[$i]).png"); $g.Dispose(); $one.Dispose()
    }
    $all.Dispose()
}
Remove-Item $work -Recurse -Force -ErrorAction SilentlyContinue
"$(@(Get-ChildItem $To -Recurse -Filter *.png | Where-Object FullName -notlike '*\raw\*').Count) pictures in $To"
