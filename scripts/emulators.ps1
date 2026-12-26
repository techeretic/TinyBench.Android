# Starts this PC's TinyBench emulators without windows, and waits until they are ready.
. (Join-Path $PSScriptRoot 'device.ps1')
$running = Get-Emulators | ForEach-Object { (& $Adb -s $_ emu avd name | Select-Object -First 1).Trim() }
foreach ($name in & "$env:ANDROID_HOME\emulator\emulator.exe" -list-avds | Where-Object { $_ -like 'TinyBench*' -and $_ -notin $running }) {
    "Starting $name"
    Start-Process "$env:ANDROID_HOME\emulator\emulator.exe" "-avd $name -no-window -no-audio -no-boot-anim -no-snapshot-save" -WindowStyle Hidden
    Start-Sleep 3
}
$end = (Get-Date).AddMinutes(4)
do {
    Start-Sleep 3
    $ready = @(Get-Emulators | Where-Object { "$(& $Adb -s $_ shell getprop sys.boot_completed)".Trim() -eq '1' })
} until ($ready.Count -ge @(& "$env:ANDROID_HOME\emulator\emulator.exe" -list-avds | Where-Object { $_ -like 'TinyBench*' }).Count -or (Get-Date) -gt $end)
"Ready: $($ready -join ', ')"
