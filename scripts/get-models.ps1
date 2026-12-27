# Downloads the models that the tests use to build\models, which isn't in git. They never go into the app.
# The list, with sizes and checksums, is the app's own: core\Model.kt.
$ErrorActionPreference = 'Stop'
$repo = Split-Path $PSScriptRoot -Parent
$folder = Join-Path $repo 'build\models'
New-Item -ItemType Directory -Force $folder | Out-Null
$list = Get-Content (Join-Path $repo 'app\src\main\java\tools\tinybench\android\core\Model.kt') -Raw
$models = [regex]::Matches($list, '"([\w.-]+\.onnx)", ([\d_]+), "([0-9a-f]{64})",\s+"([^"]+)"')
if ($models.Count -ne [regex]::Matches($list, '\.onnx"').Count -or -not $models.Count) { throw 'The list in Model.kt could not be read.' }
foreach ($model in $models) {
    $name, $sum, $copy = $model.Groups[1].Value, $model.Groups[3].Value, $model.Groups[4].Value
    $file = Join-Path $folder $name
    if ((Test-Path $file) -and (Get-FileHash $file -Algorithm SHA256).Hash -eq $sum) { continue }
    "Downloading $name"
    $new = "$file.new"
    & curl.exe -sSfL --retry 3 -o $new "https://huggingface.co/$copy/$name"
    if ($LASTEXITCODE) { throw "Could not download $name" }
    if ((Get-FileHash $new -Algorithm SHA256).Hash -ne $sum) { Remove-Item $new; throw "$name is not the file that was expected." }
    Move-Item $new $file -Force
}
