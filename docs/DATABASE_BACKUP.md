# Database backup and restore verification

Run from PowerShell after installing the MySQL client tools and setting:

\`\`\`powershell
$env:DB_HOST = "127.0.0.1"
$env:DB_PORT = "3306"
$env:DB_NAME = "<database-name>"
$env:DB_USERNAME = "<database-user>"
$env:DB_PASSWORD = "<database-password>"
.\scripts\backup-verify.ps1
\`\`\`

The script creates a consistent logical dump using mysqldump --single-transaction, restores it into a uniquely named temporary schema, compares table lists and exact row counts, and drops the temporary schema. The SQL backup remains in backups/. Store that directory on encrypted, access-controlled storage and apply a retention policy. Run regularly and retain off-machine copies; a successful local restore does not protect against loss of the same machine or storage device. Never run the script with a production user that lacks permission to create/drop the temporary verification database.
