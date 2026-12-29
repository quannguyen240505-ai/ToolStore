# Dot-source in the PowerShell that will run Maven / JAR.
# Credentials stay out of properties, source control and command history.
param([ValidateSet("dev","test","both")][string]$Mode = "both")
function Read-DbPassword([string]$Label) {
    $value = Read-Host $Label -AsSecureString
    return ([PSCredential]::new("local-db", $value)).GetNetworkCredential().Password
}
if ($Mode -in @("dev","both")) {
    $env:TOOLSTORE_DB_URL = "jdbc:mysql://localhost:3306/toolstore_dev"
    $env:TOOLSTORE_DB_USERNAME = "toolstore_dev"
    $env:TOOLSTORE_DB_PASSWORD = Read-DbPassword "MySQL toolstore_dev password"
}
if ($Mode -in @("test","both")) {
    $env:TOOLSTORE_TEST_DB_URL = "jdbc:mysql://localhost:3306/toolstore_test"
    $env:TOOLSTORE_TEST_DB_USERNAME = "toolstore_test"
    $env:TOOLSTORE_TEST_DB_PASSWORD = Read-DbPassword "MySQL toolstore_test password"
}
Write-Host "Environment configured for this terminal only."
