param(
    [string]$OutputDirectory,
    [switch]$JournalOnly,
    [string]$Container,
    [string]$Database='workpanel',
    [string]$DatabaseUser='workpanel',
    [switch]$UploadToOss,
    [string]$OssBucket,
    [string]$OssPrefix,
    [string]$OssRegion,
    [string]$OssEndpoint,
    [string]$EnvironmentFile='deploy/backend/.env'
)
$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
if (-not $OutputDirectory) { $OutputDirectory = Join-Path $repoRoot 'deploy/backend/backups' }
$backupDir = [IO.Path]::GetFullPath($OutputDirectory)
New-Item -ItemType Directory -Force -Path $backupDir | Out-Null
if ($Database -notmatch '^[a-zA-Z_][a-zA-Z0-9_]*$' -or $DatabaseUser -notmatch '^[a-zA-Z_][a-zA-Z0-9_]*$') { throw '数据库及用户名称格式无效' }
if ($Container) { $pgContainer = $Container }
else {
    $backendEnv = Join-Path $repoRoot 'deploy/backend/.env'
    $composeArgs = @('compose','--env-file',$backendEnv,'-f',(Join-Path $repoRoot 'deploy/backend/compose.yaml'))
    $pgContainer = (& docker @composeArgs ps -q data | Out-String).Trim()
    if ($LASTEXITCODE -ne 0 -or -not $pgContainer) { throw '后端 PostgreSQL 未运行' }
}
$suffix = (Get-Date -Format 'yyyyMMdd-HHmmss') + '-' + [guid]::NewGuid().ToString('N').Substring(0,8)
$backupPath = $null
if (-not $JournalOnly) {
    $backupName = "workpanel-$suffix.dump"
    $remoteDump = "/tmp/workpanel-$suffix.dump"
    $backupPath = Join-Path $backupDir $backupName
    docker exec $pgContainer pg_dump --username=$DatabaseUser --dbname=$Database --format=custom --file=$remoteDump
    if ($LASTEXITCODE -ne 0) { throw '数据库备份失败' }
    # docker cp 保持二进制内容，避免 Windows PowerShell 重定向破坏自定义格式。
    docker cp "${pgContainer}:$remoteDump" $backupPath
    if ($LASTEXITCODE -ne 0) { throw '备份下载失败' }
    docker exec $pgContainer rm $remoteDump
    if ($LASTEXITCODE -ne 0) { throw '临时备份清理失败' }
    Write-Host "备份已保存：$backupPath"
}
# 账本独立于历史备份，遗忘后可用 -JournalOnly 导出最新排除记录。
$journalSql = docker exec $pgContainer psql --username=$DatabaseUser --dbname=$Database -v ON_ERROR_STOP=1 -At -c "SELECT format('INSERT INTO memory_exclusions(company_id,actor_id,domain,scope_id,source_type,source_id) VALUES (%L,%L,%L,%L,%L,%L) ON CONFLICT DO NOTHING;',company_id,actor_id,domain,scope_id,source_type,source_id) FROM memory_exclusions ORDER BY company_id,domain,scope_id,source_type,source_id;"
if ($LASTEXITCODE -ne 0) { throw '独立遗忘账本导出失败' }
$journalPath = Join-Path $backupDir "ai-forget-journal-$suffix.sql"
[IO.File]::WriteAllText($journalPath,(($journalSql -join "`n") + "`n"),[Text.UTF8Encoding]::new($false))
Write-Host "独立遗忘账本已保存：$journalPath"
if ($UploadToOss) {
    if (-not (Get-Command ossutil -ErrorAction SilentlyContinue)) { throw '未找到 ossutil，无法上传备份到 OSS' }
    $savedEnv = @{}
    try {
        $envPath = if ([IO.Path]::IsPathRooted($EnvironmentFile)) { $EnvironmentFile } else { Join-Path $repoRoot $EnvironmentFile }
        if (Test-Path -LiteralPath $envPath) {
            foreach ($line in Get-Content -LiteralPath $envPath) {
                if ($line -match '^\s*(OSS_[A-Z0-9_]+)\s*=(.*)$') {
                    $k = $matches[1]; $v = $matches[2].Trim().Trim('"').Trim("'")
                    if (-not [Environment]::GetEnvironmentVariable($k,'Process') -and $v) {
                        $savedEnv[$k] = $null
                        [Environment]::SetEnvironmentVariable($k,$v,'Process')
                    }
                }
            }
        }
        if ($env:OSS_SECURITY_TOKEN -and -not $env:OSS_SESSION_TOKEN) {
            $savedEnv['OSS_SESSION_TOKEN'] = $null
            $env:OSS_SESSION_TOKEN = $env:OSS_SECURITY_TOKEN
        }
        $bucket = if ($OssBucket) { $OssBucket } else { $env:OSS_BUCKET }
        $prefix = if ($OssPrefix) { $OssPrefix.Trim('/') } elseif ($env:OSS_PREFIX) { $env:OSS_PREFIX.Trim('/') } else { 'workpanel' }
        $region = if ($OssRegion) { $OssRegion } elseif ($env:OSS_REGION) { $env:OSS_REGION } else { 'cn-beijing' }
        $endpoint = if ($OssEndpoint) { $OssEndpoint } elseif ($env:OSS_ENDPOINT) { $env:OSS_ENDPOINT } else { "https://oss-$region.aliyuncs.com" }
        if (-not $bucket) { throw '缺少 OSS_BUCKET（请传入 -OssBucket 或配置 deploy/backend/.env）' }
        $day = Get-Date -Format 'yyyy-MM-dd'
        $baseUri = "oss://$bucket/$prefix/backups/local/$day"
        $filesToUpload = @()
        if ($backupPath) { $filesToUpload += $backupPath }
        $filesToUpload += $journalPath
        foreach ($f in $filesToUpload) {
            $target = "$baseUri/$(Split-Path -Leaf $f)"
            & ossutil cp $f $target --region $region --endpoint $endpoint --force
            if ($LASTEXITCODE -ne 0) { throw "OSS 备份上传失败：$target" }
            Write-Host "备份已上传至 OSS：$target"
        }
    } finally {
        foreach ($k in $savedEnv.Keys) { [Environment]::SetEnvironmentVariable($k,$savedEnv[$k],'Process') }
    }
}
Write-Output $journalPath
