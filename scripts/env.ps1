# Finds this machine's Java and Android SDK for one shell: . .\scripts\env.ps1
if (-not $env:JAVA_HOME) {
    $env:JAVA_HOME = Get-ChildItem "$env:ProgramFiles\Eclipse Adoptium" -Directory -Filter 'jdk-21*' | Select-Object -Last 1 -ExpandProperty FullName
}
if (-not $env:ANDROID_HOME) { $env:ANDROID_HOME = "$env:USERPROFILE\Android\Sdk" }
# Java can't open its internal sockets when Windows gives TEMP as a short name (LONGNA~1), and then Gradle won't start.
if ($env:TEMP -like '*~*') {
    $sockets = "$env:USERPROFILE\Android\tmp"
    New-Item -ItemType Directory -Force $sockets | Out-Null
    $env:JAVA_TOOL_OPTIONS = "-Djdk.net.unixdomain.tmpdir=$sockets"
}
