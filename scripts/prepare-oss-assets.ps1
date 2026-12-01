param(
    [string]$Flutter = 'flutter',
    [switch]$SyncFromOss,
    [string]$OssBucket = $(if ($env:OSS_BUCKET) { $env:OSS_BUCKET } else { 'panduola-work' }),
    [string]$OssPrefix = $(if ($env:OSS_PREFIX) { $env:OSS_PREFIX } else { 'workpanel' }),
    [string]$OssRegion = $(if ($env:OSS_REGION) { $env:OSS_REGION } else { 'cn-beijing' })
)
$ErrorActionPreference = 'Stop'
$ossRoot = Split-Path -Parent $PSScriptRoot
$ossStage = [IO.Path]::GetFullPath((Join-Path $ossRoot 'output/oss/flutter-assets'))
$ossSourceStage = [IO.Path]::GetFullPath((Join-Path $ossRoot 'output/oss/asset-sources'))
$ossExpected = [IO.Path]::GetFullPath((Join-Path $ossRoot 'output/oss')) + [IO.Path]::DirectorySeparatorChar
if (-not $ossStage.StartsWith($ossExpected, [StringComparison]::OrdinalIgnoreCase)) { throw 'Invalid OSS staging directory' }
if (-not $ossSourceStage.StartsWith($ossExpected, [StringComparison]::OrdinalIgnoreCase)) { throw 'Invalid OSS source staging directory' }

$requiredFont = Join-Path $ossSourceStage 'assets/fonts/GenSenRoundedTW-B.ttf'
if ($SyncFromOss -or -not (Test-Path -LiteralPath $requiredFont)) {
    $ossutilCmd = Get-Command ossutil -ErrorAction SilentlyContinue
    if ($ossutilCmd -and $env:OSS_ACCESS_KEY_ID -and $env:OSS_ACCESS_KEY_SECRET) {
        New-Item -ItemType Directory -Force -Path $ossSourceStage | Out-Null
        & $ossutilCmd.Source cp -r "oss://$OssBucket/$OssPrefix/asset-sources/" "$ossSourceStage/" --region $OssRegion --force
        if ($LASTEXITCODE -ne 0) { throw 'Failed to sync runtime asset sources from OSS' }
    } elseif ($SyncFromOss) {
        throw 'SyncFromOss requires ossutil and OSS_ACCESS_KEY_ID / OSS_ACCESS_KEY_SECRET in process environment'
    }
}

Push-Location (Join-Path $ossRoot 'mobile')
try {
    & $Flutter build bundle --no-pub
    if ($LASTEXITCODE -ne 0) { throw 'Flutter asset bundle build failed' }
} finally { Pop-Location }

$ossBundle = Join-Path $ossRoot 'mobile/build/flutter_assets'
if (-not (Test-Path -LiteralPath (Join-Path $ossBundle 'FontManifest.json'))) { throw 'Flutter FontManifest is missing' }
if (Test-Path -LiteralPath $ossStage) { Remove-Item -LiteralPath $ossStage -Recurse -Force }
New-Item -ItemType Directory -Force -Path (Join-Path $ossStage 'fonts') | Out-Null
$ossCopied = 0
foreach ($ossArea in @('fonts', 'packages')) {
    $ossSource = Join-Path $ossBundle $ossArea
    if (-not (Test-Path -LiteralPath $ossSource)) { continue }
    foreach ($ossFile in Get-ChildItem -LiteralPath $ossSource -File -Recurse) {
        # 仅发布图片、字体和许可证等资源文件，执行代码仍随应用发布。
        if (@('.png', '.jpg', '.jpeg', '.webp', '.gif', '.svg', '.ttf', '.ttc', '.otf', '.woff', '.woff2', '.txt', '.md', '.json') -contains $ossFile.Extension.ToLowerInvariant()) {
            $ossRelative = $ossFile.FullName.Substring($ossBundle.Length + 1)
            $ossTarget = Join-Path $ossStage $ossRelative
            New-Item -ItemType Directory -Force -Path (Split-Path -Parent $ossTarget) | Out-Null
            Copy-Item -LiteralPath $ossFile.FullName -Destination $ossTarget
            $ossCopied++
        }
    }
}
Copy-Item -LiteralPath (Join-Path $ossBundle 'FontManifest.json') -Destination (Join-Path $ossStage 'fonts/FontManifest.json')
$ossNotice = Join-Path $ossBundle 'NOTICES.Z'
if (Test-Path -LiteralPath $ossNotice) {
    $ossSourceStream = [IO.File]::OpenRead($ossNotice)
    $ossInflater = New-Object IO.Compression.GZipStream($ossSourceStream, [IO.Compression.CompressionMode]::Decompress)
    try { $ossOutputStream = [IO.File]::Create((Join-Path $ossStage 'fonts/DEPENDENCY-NOTICES.txt')); try { $ossInflater.CopyTo($ossOutputStream) } finally { $ossOutputStream.Dispose() } } finally { $ossInflater.Dispose(); $ossSourceStream.Dispose() }
} elseif (Test-Path -LiteralPath (Join-Path $ossBundle 'NOTICES')) {
    Copy-Item -LiteralPath (Join-Path $ossBundle 'NOTICES') -Destination (Join-Path $ossStage 'fonts/DEPENDENCY-NOTICES.txt')
} else { throw 'Flutter dependency licenses are missing' }

$ossFontManifest = Get-Content -Raw -LiteralPath (Join-Path $ossStage 'fonts/FontManifest.json') | ConvertFrom-Json
foreach ($ossFamily in $ossFontManifest) {
    foreach ($ossFont in $ossFamily.fonts) {
        $candidates = @(
            (Join-Path $ossSourceStage $ossFont.asset),
            (Join-Path $ossRoot ('mobile/' + $ossFont.asset)),
            (Join-Path $ossStage $ossFont.asset)
        )
        if (-not ($candidates | Where-Object { Test-Path -LiteralPath $_ })) {
            throw "Declared font missing: $($ossFont.asset)"
        }
    }
}
if (-not (Test-Path -LiteralPath $requiredFont)) {
    Write-Warning "OSS asset source staging missing ($requiredFont). Pass -SyncFromOss with OSS credentials before publishing a full release."
}
Write-Output "OSS_RUNTIME_ASSETS_PREPARED=$ossCopied"
