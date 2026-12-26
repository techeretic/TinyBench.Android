# Shared by the other scripts, and handy in a shell to use the app by hand on an emulator or a phone:
#   . .\scripts\device.ps1            picks the only emulator that runs, or: Use-Device <serial>
#   Open-Tool 'Merge PDF'; Tap '^Files$'; Shot merge      pictures go to app\build\shots
. (Join-Path $PSScriptRoot 'env.ps1')
$Repo = Split-Path $PSScriptRoot -Parent
$Adb = "$env:ANDROID_HOME\platform-tools\adb.exe"
$App = 'tools.tinybench.android'
$Shots = Join-Path $Repo 'app\build\shots'
$script:Device = $env:ANDROID_SERIAL

function Get-Emulators { & $Adb devices | Where-Object { $_ -match '^(emulator-\d+)\s+device$' } | ForEach-Object { $matches[1] } }
function Use-Device($serial) { $script:Device = $serial }
function Invoke-Adb { & $Adb -s $script:Device @args }

# Runs Gradle and shows only what went wrong. True if all went well.
function Invoke-Gradle([string[]]$tasks) {
    Push-Location $Repo
    try {
        $said = & .\gradlew.bat @tasks --continue --parallel --console=plain 2>&1
        $worked = $LASTEXITCODE -eq 0
        $said | Where-Object { "$_" -match '^e: |^w: |ERROR:|FAILED$|Missing class' } | Select-Object -First 30 | Out-Host
        $worked
    } finally { Pop-Location }
}
function Get-Apk($kind) { (Get-ChildItem (Join-Path $Repo "app\build\outputs\apk\$kind") -Filter *.apk | Select-Object -First 1).FullName }

# On a phone other apps can be in front, and their screens are nobody's business.
function Test-Front { [bool](Invoke-Adb shell dumpsys window | Select-String "mCurrentFocus.*($App|documentsui|photopicker|providers.media)") }
function Shot($name) {
    if (-not (Test-Front)) { throw 'TinyBench is not in front.' }
    New-Item -ItemType Directory -Force $Shots | Out-Null
    Invoke-Adb shell screencap -p /data/local/tmp/shot.png
    Invoke-Adb pull /data/local/tmp/shot.png (Join-Path $Shots "$name.png") | Out-Null
    Invoke-Adb shell rm /data/local/tmp/shot.png
}
# Several pictures next to each other.
function Join-Shots([string[]]$names, $to) {
    Add-Type -AssemblyName System.Drawing
    $sheet = New-Object Drawing.Bitmap (400 * $names.Count), 889
    $g = [Drawing.Graphics]::FromImage($sheet); $g.InterpolationMode = 'HighQualityBicubic'
    for ($i = 0; $i -lt $names.Count; $i++) {
        $one = [Drawing.Image]::FromFile((Join-Path $Shots "$($names[$i]).png"))
        $g.DrawImage($one, $i * 400, 0, 400, 889); $one.Dispose()
    }
    $sheet.Save((Join-Path $Shots "$to.png")); $g.Dispose(); $sheet.Dispose()
}

function Get-Nodes {
    Invoke-Adb shell uiautomator dump /data/local/tmp/screen.xml | Out-Null
    $text = [Text.Encoding]::UTF8.GetString([Text.Encoding]::Default.GetBytes((Invoke-Adb shell cat /data/local/tmp/screen.xml) -join ''))
    ([xml]$text).SelectNodes('//node')
}
function Find-Node($match) { Get-Nodes | Where-Object { $_.text -match $match -or $_.'content-desc' -match $match } | Select-Object -First 1 }
function Push-Node($node, [switch]$Long) {
    $m = [regex]::Matches($node.bounds, '\d+')
    $x = [int](([int]$m[0].Value + [int]$m[2].Value) / 2); $y = [int](([int]$m[1].Value + [int]$m[3].Value) / 2)
    if ($Long) { Invoke-Adb shell input swipe $x $y $x $y 900 } else { Invoke-Adb shell input tap $x $y }
    Start-Sleep -Milliseconds 600
}
# Taps what has this text or name, and scrolls down to look for it.
function Tap($match, [switch]$Long, [int]$Scrolls = 6) {
    for ($i = 0; $i -le $Scrolls; $i++) {
        $node = Find-Node $match
        if ($node) { Push-Node $node -Long:$Long; return }
        Invoke-Adb shell input swipe 540 1700 540 1000 300
        Start-Sleep -Milliseconds 500
    }
    throw "Not found: $match"
}
function Write-In($label, $text) { Tap $label; Invoke-Adb shell input text ($text -replace ' ', '%s') }
# Puts a file in Downloads, where the file picker finds it. Remove-Sample takes it away again.
function Send-Sample($file, $name = (Split-Path $file -Leaf)) {
    Invoke-Adb push $file "/sdcard/Download/$name" | Out-Null
    Invoke-Adb shell content call --uri content://media --method scan_file --arg "/sdcard/Download/$name" | Out-Null
}
function Remove-Sample($name) {
    Invoke-Adb shell rm "/sdcard/Download/$name"
    Invoke-Adb shell content call --uri content://media --method scan_file --arg "/sdcard/Download/$name" | Out-Null
}
function Open-Tool($name, [switch]$Dark) {
    # Signs such as arrows do not survive the way from the device.
    $title = "^$([regex]::Escape($name) -replace '[^\x00-\x7F]+', '.+')$"
    Invoke-Adb shell cmd uimode night $(if ($Dark) { 'yes' } else { 'no' }) | Out-Null
    Invoke-Adb shell am start -S -W -n "$App/.MainActivity" | Out-Null
    Start-Sleep -Milliseconds 600
    # The groups on the home screen are folded at first. The two tools that make text are not in the group of the site.
    if (-not (Find-Node $title)) {
        $group = if ($name -in "Image to Text (OCR)", "PDF to Text") { "text" } else { (Select-String -Path (Join-Path $Repo "app\src\main\java\tools\tinybench\android\generated\Catalog.kt") -Pattern "`"$([regex]::Escape($name))`", `"(\w+)`"").Matches[0].Groups[1].Value }
        Tap "^$group$"
    }
    Tap $title
}

if (-not $script:Device) { $script:Device = Get-Emulators | Select-Object -First 1 }
