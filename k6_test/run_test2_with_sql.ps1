# Hardcoded runtime parameters (no CLI arguments needed)
$BaseUrl = "http://127.0.0.1:8081"
$UserToken = "eyJhbGciOiJIUzI1NiJ9.eyJleHAiOjE3NzU0MDg0MDgsInVzZXJJZCI6NH0.KkjV3E_5xe2kNuo3mlxWLdCsvarJHel4iMcpexZZTkU"
$AddressBookId = 2
$OrderAmount = 12.5
$PayOrderNumber = "428590427143147520"
$TestRunTag = "k6_$(Get-Date -Format yyyyMMdd_HHmmss)"
$MysqlHost = "127.0.0.1"
$MysqlPort = 3306
$MysqlUser = "root"
$MysqlPassword = "123456"
$MysqlDatabase = "sky_take_out"

$env:BASE_URL = $BaseUrl
$env:USER_TOKEN = $UserToken
$env:ADDRESS_BOOK_ID = "$AddressBookId"
$env:ORDER_AMOUNT = "$OrderAmount"
$env:PAY_ORDER_NUMBER = $PayOrderNumber
$env:TEST_RUN_TAG = $TestRunTag

$baseUri = [System.Uri]$BaseUrl
Write-Host ("Preflight: checking {0}:{1} ..." -f $baseUri.Host, $baseUri.Port)
$conn = Test-NetConnection -ComputerName $baseUri.Host -Port $baseUri.Port -WarningAction SilentlyContinue
if (-not $conn.TcpTestSucceeded) {
  throw ("Backend is not reachable at {0}:{1}. Start service or fix port first." -f $baseUri.Host, $baseUri.Port)
}

Write-Host "[1/3] Running k6 with TEST_RUN_TAG=$TestRunTag ..."
$scriptDir = $PSScriptRoot
$k6Script = Join-Path $scriptDir "test2.js"
k6 run $k6Script
if ($LASTEXITCODE -ne 0 -and $LASTEXITCODE -ne 99) {
  throw "k6 run failed with exit code $LASTEXITCODE"
}
if ($LASTEXITCODE -eq 99) {
  Write-Warning "k6 thresholds were crossed (exit code 99). Continue to SQL post-check."
}

$sqlFile = Join-Path $scriptDir ("postcheck_{0}.sql" -f $TestRunTag)
if (!(Test-Path $sqlFile)) {
  $fallback = Get-ChildItem -Path $scriptDir -Filter "postcheck_*.sql" -File | Sort-Object LastWriteTime -Descending | Select-Object -First 1
  if ($null -eq $fallback) {
    throw "Post-check SQL file not found: $sqlFile"
  }
  Write-Warning ("Expected SQL not found by tag. Fallback to latest file: " + $fallback.FullName)
  $sqlFile = $fallback.FullName
}

Write-Host "[2/3] Running SQL post-checks from $sqlFile ..."
$mysqlCmd = Get-Command mysql -ErrorAction SilentlyContinue
if ($null -eq $mysqlCmd) {
  throw "mysql client not found in PATH. Install mysql client or run SQL file manually."
}

$env:MYSQL_PWD = $MysqlPassword
& mysql -h $MysqlHost -P $MysqlPort -u $MysqlUser $MysqlDatabase --default-character-set=utf8mb4 -e "source $((Resolve-Path $sqlFile).Path.Replace('\\','/'));"
if ($LASTEXITCODE -ne 0) {
  throw "mysql post-check failed with exit code $LASTEXITCODE"
}

Write-Host "[3/3] Completed."
Write-Host ("Summary JSON: " + (Join-Path $scriptDir ("summary_{0}.json" -f $TestRunTag)))
Write-Host "Post-check SQL: $sqlFile"
