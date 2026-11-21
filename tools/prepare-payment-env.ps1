$ErrorActionPreference = 'Stop'
$script:quoteValues = $true
function Read-EnvFile([string]$Path) {
    $values = @{}
    if (Test-Path $Path) {
        foreach ($line in Get-Content $Path) {
            if ($line -match '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=(.*)$') {
                $value = $Matches[2].Trim()
                if ($value.Length -ge 2 -and (($value.StartsWith('"') -and $value.EndsWith('"')) -or ($value.StartsWith("'") -and $value.EndsWith("'")))) {
                    $value = $value.Substring(1, $value.Length - 2)
                }
                $values[$Matches[1]] = $value
            }
        }
    }
    return $values
}
function New-LocalPassword {
    $bytes = New-Object byte[] 24
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    return ([BitConverter]::ToString($bytes)).Replace('-', '').ToLowerInvariant()
}
function Add-Missing([string]$Key, [string]$Value) {
    if (-not $script:target.ContainsKey($Key)) {
        if ([string]::IsNullOrWhiteSpace($Value)) { throw "No value supplied for $Key" }
        # Literal dotenv values; dollar signs are not expanded by Compose inside single quotes.
        if ($Value.Contains("'") -or $Value.Contains("`r") -or $Value.Contains("`n")) {
            throw "Set $Key manually in .env: this script cannot quote its value safely."
        }
        if ($script:quoteValues) {
            $script:lines.Add("$Key='$Value'")
        } else {
            if ($Value -notmatch '^[A-Za-z0-9:/?&=._%@,+\-]+$') {
                throw "Set $Key manually: a value shared by Compose and Spring properties needs compatible escaping."
            }
            $script:lines.Add("$Key=$Value")
        }
        $script:target[$Key] = $Value
    } elseif ([string]::IsNullOrWhiteSpace($script:target[$Key])) {
        throw "Existing $Key in .env is empty; fill it before continuing."
    }
}
function Prefer-Source($Source, [string]$Key, [string]$Fallback) {
    if ($Source.ContainsKey($Key) -and -not [string]::IsNullOrWhiteSpace($Source[$Key])) { return $Source[$Key] }
    return $Fallback
}
function Save-AddedSettings([string]$Path) {
    if ($script:lines.Count -gt 0) {
        if (Test-Path $Path) {
            Copy-Item $Path ($Path + '.backup-' + (Get-Date -Format 'yyyyMMdd-HHmmssfff'))
        }
        $utf8 = New-Object System.Text.UTF8Encoding($false)
        [IO.File]::AppendAllText($Path, "`r`n# Payment integration`r`n" + ($script:lines -join "`r`n") + "`r`n", $utf8)
    }
    Write-Host "Environment prepared. Added $($script:lines.Count) settings. Existing settings were retained."
}

$root = Split-Path $PSScriptRoot -Parent
$workspace = Split-Path $root -Parent
$path = Join-Path $root '.env'
$script:target = Read-EnvFile $path
$script:lines = New-Object 'System.Collections.Generic.List[string]'
foreach ($key in @('USER_DB_PASSWORD','AUTH_DB_PASSWORD','AUTH_REGISTRATION_KEY')) {
    if (-not $script:target.ContainsKey($key) -or [string]::IsNullOrWhiteSpace($script:target[$key])) {
        throw "Set the existing $key in api-gateway/.env first. Do not replace existing database passwords or registration keys."
    }
}
$order = Read-EnvFile (Join-Path $workspace 'order-service/.env')
$payment = Read-EnvFile (Join-Path $workspace 'payment-service/.env')
foreach ($entry in @(@('ORDER_DB_NAME','order_service_db'),@('ORDER_DB_USER','order_app'),@('ORDER_DB_PASSWORD',(New-LocalPassword)),@('ORDER_PORT','8083'))) {
    $key=$entry[0];$value=Prefer-Source $order $key $entry[1]
    if ($order.ContainsKey($key) -and $script:target.ContainsKey($key) -and $script:target[$key] -ne $order[$key]) {
        throw "$key differs between Order and Gateway .env files. Reconcile it before reusing the existing Order database volume."
    }
    Add-Missing $key $value
}
foreach ($entry in @(@('PAYMENT_MONGO_DB','payment_service_db'),@('PAYMENT_MONGO_USER','payment_dev'),@('PAYMENT_MONGO_PASSWORD',(New-LocalPassword)))) {
    $key=$entry[0];$value=Prefer-Source $payment $key $entry[1]
    if ($payment.ContainsKey($key) -and $script:target.ContainsKey($key) -and $script:target[$key] -ne $payment[$key]) {
        throw "$key differs between Payment and Gateway .env files. Reconcile it before reusing the existing MongoDB volume."
    }
    Add-Missing $key $value
}
$user=[Uri]::EscapeDataString($script:target['PAYMENT_MONGO_USER'])
$password=[Uri]::EscapeDataString($script:target['PAYMENT_MONGO_PASSWORD'])
$db=[Uri]::EscapeDataString($script:target['PAYMENT_MONGO_DB'])
Add-Missing 'PAYMENT_MONGODB_URI_DOCKER' "mongodb://${user}:${password}@payment-mongodb:27017/${db}?authSource=admin&serverSelectionTimeoutMS=5000"
Add-Missing 'PAYMENT_PORT' '8084'
Add-Missing 'PAYMENT_EVENTS_TOPIC' 'payment-events'
Add-Missing 'KAFKA_PORT' '9092'
Save-AddedSettings $path
