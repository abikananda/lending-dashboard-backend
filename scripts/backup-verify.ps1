param(
    [string]$Database = $env:DB_NAME,
    [string]$BackupDirectory = (Join-Path $PSScriptRoot "..\backups"),
    [string]$MysqlHost = $(if ($env:DB_HOST) { $env:DB_HOST } else { "127.0.0.1" }),
    [int]$MysqlPort = $(if ($env:DB_PORT) { [int]$env:DB_PORT } else { 3306 })
)
$ErrorActionPreference = "Stop"
if ([string]::IsNullOrWhiteSpace($Database) -or [string]::IsNullOrWhiteSpace($env:DB_USERNAME) -or [string]::IsNullOrWhiteSpace($env:DB_PASSWORD)) {
    throw "Set DB_NAME, DB_USERNAME and DB_PASSWORD before running this backup verification."
}
foreach ($tool in @("mysqldump.exe", "mysql.exe")) {
    if (-not (Get-Command $tool -ErrorAction SilentlyContinue)) { throw "$tool was not found on PATH." }
}
New-Item -ItemType Directory -Force -Path $BackupDirectory | Out-Null
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$backup = Join-Path $BackupDirectory "$Database-$stamp.sql"
$verifyDb = ($Database + "_verify_" + $stamp).ToLowerInvariant() -replace "[^a-z0-9_]", "_"
$env:MYSQL_PWD = $env:DB_PASSWORD
try {
    $dumpArgs = @("--host=$MysqlHost", "--port=$MysqlPort", "--user=$($env:DB_USERNAME)", "--single-transaction", "--routines", "--triggers", "--events", "--hex-blob", $Database)
    $dump = Start-Process -FilePath "mysqldump.exe" -ArgumentList $dumpArgs -NoNewWindow -Wait -PassThru -RedirectStandardOutput $backup
    if ($dump.ExitCode -ne 0 -or (Get-Item $backup).Length -eq 0) { throw "mysqldump failed (exit=$($dump.ExitCode))." }

    & mysql.exe "--host=$MysqlHost" "--port=$MysqlPort" "--user=$($env:DB_USERNAME)" --execute="CREATE DATABASE $verifyDb"
    if ($LASTEXITCODE -ne 0) { throw "Could not create isolated restore-verification database." }

    $restoreCommand = 'mysql.exe --host={0} --port={1} --user={2} {3} < "{4}"' -f $MysqlHost,$MysqlPort,$env:DB_USERNAME,$verifyDb,$backup
    & cmd.exe /d /c $restoreCommand
    if ($LASTEXITCODE -ne 0) { throw "Backup restore verification failed (exit=$LASTEXITCODE)." }

    $sourceTables = & mysql.exe "--host=$MysqlHost" "--port=$MysqlPort" "--user=$($env:DB_USERNAME)" --batch --skip-column-names --execute="SELECT table_name FROM information_schema.tables WHERE table_schema='$Database' AND table_type='BASE TABLE' ORDER BY table_name"
    $verifyTables = & mysql.exe "--host=$MysqlHost" "--port=$MysqlPort" "--user=$($env:DB_USERNAME)" --batch --skip-column-names --execute="SELECT table_name FROM information_schema.tables WHERE table_schema='$verifyDb' AND table_type='BASE TABLE' ORDER BY table_name"
    if (($sourceTables -join ",") -ne ($verifyTables -join ",")) { throw "Restored table list does not match source database." }
    foreach ($table in $sourceTables) {
        $sourceCount = & mysql.exe "--host=$MysqlHost" "--port=$MysqlPort" "--user=$($env:DB_USERNAME)" --batch --skip-column-names --execute="SELECT COUNT(*) FROM $Database.$table"
        $restoreCount = & mysql.exe "--host=$MysqlHost" "--port=$MysqlPort" "--user=$($env:DB_USERNAME)" --batch --skip-column-names --execute="SELECT COUNT(*) FROM $verifyDb.$table"
        if ($LASTEXITCODE -ne 0 -or "$sourceCount" -ne "$restoreCount") { throw "Row-count verification failed for table $table." }
    }
    Write-Host "Backup and isolated restore verification succeeded: $backup"
}
finally {
    & mysql.exe "--host=$MysqlHost" "--port=$MysqlPort" "--user=$($env:DB_USERNAME)" --execute="DROP DATABASE IF EXISTS $verifyDb" | Out-Null
    Remove-Item Env:MYSQL_PWD -ErrorAction SilentlyContinue
}
