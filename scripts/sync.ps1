# Copies names, colours, icons and fonts, so all versions of TinyBench look the same. What iOS has comes from iOS.
# Tools and icons it lacks come from the website, in the same form.
#   powershell -File scripts/sync.ps1 -Ios C:\path\to\TinyBench.iOS -Site C:\path\to\TinyBench.Tools
param([Parameter(Mandatory)][string]$Ios, [Parameter(Mandatory)][string]$Site)
$ErrorActionPreference = 'Stop'
$from = Join-Path $Ios 'Shared\Generated'
$main = Join-Path (Split-Path $PSScriptRoot -Parent) 'app\src\main'
$code = Join-Path $main 'java\tools\tinybench\android\generated'
foreach ($d in $code, "$main\res\drawable", "$main\res\font", "$main\res\raw") { New-Item -ItemType Directory -Force $d | Out-Null }
$utf8 = New-Object Text.UTF8Encoding $false
function Save($path, $text) { [IO.File]::WriteAllText($path, ($text -replace "`r`n", "`n"), $utf8) }
$note = '// Made by scripts/sync.ps1. Do not edit.'

# Colours
$swift = [IO.File]::ReadAllText("$from\Tokens.swift")
$pair = 'TokenPair\(light: 0x(\w{6}), dark: 0x(\w{6})\)'
$out = @"
$note
package tools.tinybench.android.generated

data class TokenPair(val light: Long, val dark: Long)

data class CategoryTokens(val fill: TokenPair, val ink: TokenPair)

object Tokens {

"@
foreach ($m in [regex]::Matches($swift, "static let (\w+) = $pair")) {
    $g = $m.Groups
    $out += "    val $($g[1].Value) = TokenPair(0xFF$($g[2].Value), 0xFF$($g[3].Value))`n"
}
$out += "`n    val categories = mapOf(`n"
foreach ($m in [regex]::Matches($swift, "`"(\w+)`": CategoryTokens\(\s*fill: $pair,\s*ink: $pair")) {
    $g = $m.Groups
    $out += "        `"$($g[1].Value)`" to CategoryTokens(TokenPair(0xFF$($g[2].Value), 0xFF$($g[3].Value)), TokenPair(0xFF$($g[4].Value), 0xFF$($g[5].Value))),`n"
}
Save "$code\Tokens.kt" ($out + "    )`n}`n")

# Tools
$catalog = [IO.File]::ReadAllText("$from\catalog.json") | ConvertFrom-Json
$icons = @{}
Get-ChildItem "$from\Site.xcassets" -Directory -Filter 'tool-*' | ForEach-Object {
    $icons[($_.Name -replace '^tool-' -replace '\.imageset$')] = [IO.File]::ReadAllText((Join-Path $_.FullName 'icon.svg'))
}

# What only the website has. Its files are JavaScript, but every entry has the same plain form.
$used = 'packages/tools/src/tools/registry.js', 'packages/tools/src/lib/icons.ts'
if (git -C $Site status --porcelain -- $used) { throw 'The website checkout has changes that are not committed.' }
function Get-Field($entry, $name) {
    $m = [regex]::Match($entry, "(?m)^    ${name}: '((?:[^'\\]|\\.)*)',")
    if (-not $m.Success) { throw "The website's tool list has an entry without $name" }
    $m.Groups[1].Value -replace '\\(.)', '$1'
}
$registry = [IO.File]::ReadAllText("$Site\packages\tools\src\tools\registry.js") -replace "`r`n", "`n"
$tools = New-Object Collections.Generic.List[object]
foreach ($t in $catalog.tools) { $tools.Add($t) }
foreach ($m in [regex]::Matches($registry, '(?s)  \{\n(    slug: .*?)\n  \}')) {
    $entry = $m.Groups[1].Value
    $slug = Get-Field $entry slug
    if ($catalog.tools.slug -contains $slug) { continue }
    $tools.Add([pscustomobject]@{ slug = $slug; name = Get-Field $entry name; category = Get-Field $entry category; icon = Get-Field $entry icon })
}
$stated = [regex]::Matches($registry, '(?m)^    slug: ').Count
if ($tools.Count -ne $stated) { throw "The website lists $stated tools, but $($tools.Count) were read." }
$library = [IO.File]::ReadAllText("$Site\packages\tools\src\lib\icons.ts")
foreach ($name in $tools.icon | Sort-Object -Unique) {
    if ($icons[$name]) { continue }
    $m = [regex]::Match($library, "(?m)^  '?$([regex]::Escape($name))'?: '([^']*)',")
    if (-not $m.Success) { throw "The website has no icon called $name" }
    $icons[$name] = "<svg>$($m.Groups[1].Value)</svg>"
}
function Res($icon) { 'tool_' + ($icon -replace '-', '_' -creplace '([A-Z])', '_$1').ToLower() }
$out = @"
$note
package tools.tinybench.android.generated

import androidx.annotation.DrawableRes
import tools.tinybench.android.R

data class SiteTool(val slug: String, val name: String, val category: String, @param:DrawableRes val icon: Int)

object Catalog {
    val tools = listOf(

"@
foreach ($t in $tools) {
    $out += "        SiteTool(`"$($t.slug)`", `"$($t.name)`", `"$($t.category)`", R.drawable.$(Res $t.icon)),`n"
}
Save "$code\Catalog.kt" ($out + "    )`n}`n")

# Icons: the few SVG shapes the site uses, as Android vectors
function Num($e, $n) {
    $v = $e.GetAttribute($n)
    if ($v) { [double]::Parse($v, [Globalization.CultureInfo]::InvariantCulture) } else { 0.0 }
}
function Txt($n) { ([double]$n).ToString('0.###', [Globalization.CultureInfo]::InvariantCulture) }
foreach ($icon in $icons.Keys) {
    $svg = [xml]$icons[$icon]
    $paths = ''
    foreach ($e in $svg.DocumentElement.ChildNodes) {
        switch ($e.LocalName) {
            'path' { $data = $e.GetAttribute('d') }
            'circle' {
                $r = Num $e r; $c = Txt $r
                $data = "M$(Txt ((Num $e cx) - $r)),$(Txt (Num $e cy))a$c,$c 0 1,0 $(Txt (2 * $r)),0a$c,$c 0 1,0 $(Txt (-2 * $r)),0"
            }
            'ellipse' {
                $r = Num $e rx; $x = Txt $r; $y = Txt (Num $e ry)
                $data = "M$(Txt ((Num $e cx) - $r)),$(Txt (Num $e cy))a$x,$y 0 1,0 $(Txt (2 * $r)),0a$x,$y 0 1,0 $(Txt (-2 * $r)),0"
            }
            'rect' {
                $r = Num $e rx; $c = Txt $r
                $w = Txt ((Num $e width) - 2 * $r); $h = Txt ((Num $e height) - 2 * $r)
                $data = "M$(Txt ((Num $e x) + $r)),$(Txt (Num $e y))h${w}a$c,$c 0 0 1 $c,${c}v${h}a$c,$c 0 0 1 -$c,${c}h-${w}a$c,$c 0 0 1 -$c,-${c}v-${h}a$c,$c 0 0 1 $c,-${c}z"
            }
            default { throw "tool-${icon}: <$($e.LocalName)> isn't supported yet" }
        }
        if ($e.GetAttribute('transform')) { throw "tool-${icon}: a transform isn't supported yet" }
        # Android has no dashed lines in pictures like these, so those are whole.
        $width = if ($e.GetAttribute('stroke-width')) { $e.GetAttribute('stroke-width') } else { '2' }
        $fill = if ($e.GetAttribute('fill')) { ' android:fillColor="#000"' } else { '' }
        $paths += "    <path android:pathData=`"$data`"$fill android:strokeColor=`"#000`" android:strokeWidth=`"$width`" android:strokeLineCap=`"round`" android:strokeLineJoin=`"round`" />`n"
    }
    Save "$main\res\drawable\$(Res $icon).xml" @"
<!-- Made by scripts/sync.ps1. Do not edit. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">
$paths</vector>

"@
}

# Fonts, and where it all came from
foreach ($f in 'Inter-Regular', 'Inter-SemiBold', 'Inter-Bold', 'SpaceGrotesk-Bold') {
    Copy-Item "$from\Fonts\$f.ttf" "$main\res\font\$($f.ToLower() -replace '-', '_').ttf" -Force
}
foreach ($f in 'Inter', 'SpaceGrotesk') { Copy-Item "$from\Fonts\$f-LICENSE.txt" "$main\res\raw\$($f.ToLower())_license.txt" -Force }
Save (Join-Path $PSScriptRoot 'source.json') "{`n  `"ios`": `"$(git -C $Ios rev-parse HEAD)`",`n  `"site`": `"$(git -C $Site rev-parse HEAD)`"`n}`n"
"Synced $($catalog.tools.Count) tools from iOS, $($tools.Count - $catalog.tools.Count) from the website, and $($icons.Keys.Count) icons"
