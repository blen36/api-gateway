param(
    [string]$GatewayUrl = 'http://localhost:8082',
    [System.Management.Automation.PSCredential]$AdminCredential,
    [ValidateRange(1,20)][int]$MaxAttempts = 10
)
$ErrorActionPreference = 'Stop'
if (-not $AdminCredential) { $AdminCredential = Get-Credential -Message 'Existing ADMIN login and password from Authentication Service' }
if (-not $AdminCredential) { throw 'Admin credentials are required to create a catalog item.' }
function Api([string]$Method,[string]$Path,$Body,[string]$Token) {
    $requestArgs=@{Method=$Method;Uri=($GatewayUrl.TrimEnd('/')+$Path);TimeoutSec=35}
    if($Token){$requestArgs.Headers=@{Authorization="Bearer $Token"}}
    if($null -ne $Body){$requestArgs.ContentType='application/json';$requestArgs.Body=($Body|ConvertTo-Json -Depth 8 -Compress)}
    Invoke-RestMethod @requestArgs
}
$adminLogin = @{login=$AdminCredential.UserName;password=$AdminCredential.GetNetworkCredential().Password}
$admin = Api 'POST' '/api/v1/auth/login' $adminLogin ''
$adminLogin.Clear()
if(-not $admin.accessToken){throw 'Login response has no accessToken.'}
$suffix=[Guid]::NewGuid().ToString('N').Substring(0,12)
$login="payment.smoke.$suffix"
$password='Smoke!'+[Guid]::NewGuid().ToString('N')
$email="$login@example.test"
$registration=Api 'POST' '/api/v1/auth/register' @{name='Payment';surname='Smoke';birthDate='2000-01-01';email=$email;login=$login;password=$password} ''
$buyer=Api 'POST' '/api/v1/auth/login' @{login=$login;password=$password} ''
$password=$null
$item=Api 'POST' '/api/v1/items' @{name="Payment smoke $suffix";price=19.90} $admin.accessToken
$order=Api 'POST' '/api/v1/orders' @{email=$email;items=@(@{itemId=$item.id;quantity=1})} $buyer.accessToken
Write-Host "Created test user $($registration.userId), item $($item.id), order $($order.id)."
$success=$false
for($attempt=1;$attempt -le $MaxAttempts;$attempt++){
    $payment=Api 'POST' '/api/v1/payments' @{orderId=$order.id} $buyer.accessToken
    $expected=if($payment.status -eq 'SUCCESS'){'PAID'}else{'PAYMENT_FAILED'}
    $observed=$null
    for($poll=0;$poll -lt 20;$poll++){
        $observed=Api 'GET' "/api/v1/orders/$($order.id)" $null $buyer.accessToken
        if($observed.status -eq $expected){break}
        Start-Sleep -Seconds 2
    }
    if($observed.status -ne $expected){throw "Kafka propagation failed: payment $($payment.id) is $($payment.status), order is $($observed.status), expected $expected. Inspect payment-service/order-service logs and payment-events.DLT."}
    Write-Host "Attempt ${attempt}: payment $($payment.status), order $($observed.status)."
    if($payment.status -eq 'SUCCESS'){$success=$true;break}
}
if(-not $success){throw "All $MaxAttempts attempts returned FAILED. The random provider can produce this result; the successful path has not been verified."}
$from=[Uri]::EscapeDataString([DateTime]::UtcNow.AddHours(-1).ToString('yyyy-MM-ddTHH:mm:ssZ'))
$to=[Uri]::EscapeDataString([DateTime]::UtcNow.AddHours(1).ToString('yyyy-MM-ddTHH:mm:ssZ'))
$total=Api 'GET' "/api/v1/payments/total?from=$from&to=$to&status=SUCCESS" $null $buyer.accessToken
if([decimal]$total.totalAmount -ne [decimal]19.90){throw "Unexpected successful payment total: $($total.totalAmount)"}
Write-Host 'PASS: Gateway -> Auth/User -> Order -> Payment -> MongoDB -> Kafka -> Order(PAID).'
Write-Host 'Test records are retained for review. This script creates new test data each time.'
