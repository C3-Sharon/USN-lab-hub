param(
    [string]$BaseUrl = "http://127.0.0.1:8082",
    [string]$AdminMemberId = "admin",
    [string]$AdminPassword = "admin123",
    [long]$ComponentId = 1
)

$ErrorActionPreference = "Stop"

function New-Key { return [guid]::NewGuid().ToString() }

function Api {
    param([string]$Method, [string]$Path, [string]$Token, $Body, [hashtable]$Extra = @{})
    $headers = @{}
    if ($Token) { $headers["Authorization"] = "Bearer $Token" }
    foreach ($k in $Extra.Keys) { $headers[$k] = $Extra[$k] }
    try {
        $params = @{ Uri = "$BaseUrl$Path"; Method = $Method; Headers = $headers; TimeoutSec = 20 }
        if ($null -ne $Body) {
            $params.ContentType = "application/json"
            $params.Body = ($Body | ConvertTo-Json -Depth 8)
        }
        $resp = Invoke-RestMethod @params
        return @{ Ok = $true; Code = [int]$resp.code; Data = $resp.data; Reason = "" }
    } catch {
        $status = 0
        if ($_.Exception.Response) { $status = [int]$_.Exception.Response.StatusCode.value__ }
        $reason = ""; $raw = $null
        if ($_.ErrorDetails.Message) { $raw = $_.ErrorDetails.Message }
        if (-not $raw -and $_.Exception.Response) {
            try {
                $stream = $_.Exception.Response.GetResponseStream()
                if ($stream) {
                    $reader = New-Object System.IO.StreamReader($stream)
                    try { $raw = $reader.ReadToEnd() } finally { $reader.Dispose() }
                }
            } catch { }
        }
        if ($raw) {
            try { $p = $raw | ConvertFrom-Json; $reason = $p.reason } catch { }
        }
        return @{ Ok = $false; Code = $status; Reason = $reason; Data = $null }
    }
}

function W {
    param([string]$Method, [string]$Path, [string]$Token, $Body,
          [string]$Key, [string]$IfMatch, [string]$IfNoneMatch)
    $extra = @{}
    if ($Key) { $extra["Idempotency-Key"] = $Key }
    if ($IfMatch) { $extra["If-Match"] = $IfMatch }
    if ($IfNoneMatch) { $extra["If-None-Match"] = $IfNoneMatch }
    return Api -Method $Method -Path $Path -Token $Token -Body $Body -Extra $extra
}

function New-Project([string]$token, [string]$suffix) {
    $r = Api -Method POST -Path "/api/projects" -Token $token -Body @{ code = "W51F-$suffix"; name = "W51F $suffix" }
    if (-not $r.Ok) { throw "create project failed: code=$($r.Code) reason=$($r.Reason)" }
    return [long]$r.Data.id
}

function New-Product([string]$token, [long]$projectId, [string]$code) {
    $path = "/api/projects/$projectId/hardware-products"
    $r = W -Method POST -Path $path -Token $token -Key (New-Key) -Body @{ code = $code; name = "W51F Board"; category = "ControlBoard"; ownerId = 1 }
    if (-not $r.Ok) { throw "create product failed: $($r.Reason)" }
    return [long]$r.Data.id
}

function New-Version([string]$token, [long]$projectId, [long]$productId) {
    $path = "/api/projects/$projectId/hardware-products/$productId/versions"
    $r = W -Method POST -Path $path -Token $token -Key (New-Key) -Body @{ versionNo = "V1.0" }
    if (-not $r.Ok) { throw "create version failed" }
    return [long]$r.Data.id
}

function Publish-Version([string]$token, [long]$projectId, [long]$productId, [long]$versionId) {
    $path = "/api/projects/$projectId/hardware-products/$productId/versions/$versionId/publish"
    $r = W -Method POST -Path $path -Token $token -Key (New-Key) -IfMatch '"0"'
    if (-not $r.Ok) { throw "publish version failed: $($r.Reason)" }
}

function Link-Version([string]$token, [long]$projectId, [long]$versionId) {
    $path = "/api/projects/$projectId/hardware-versions"
    $r = W -Method POST -Path $path -Token $token -Key (New-Key) -Body @{ hardwareVersionId = $versionId }
    if (-not $r.Ok) { throw "link version failed: $($r.Reason)" }
}

function Publish-Bom([string]$token, [long]$projectId, [long]$productId, [long]$versionId, [long]$componentId) {
    $bomPath = "/api/projects/$projectId/hardware-products/$productId/versions/$versionId/boms"
    $bom = W -Method POST -Path $bomPath -Token $token -Key (New-Key) -Body @{ bomVersion = "B1"; lines = @(@{ componentId = $componentId; quantity = 2; unit = "PCS" }) }
    if (-not $bom.Ok) { throw "create bom failed: $($bom.Reason)" }
    $bomId = [long]$bom.Data.id
    $pub = W -Method POST -Path "$bomPath/$bomId/publish" -Token $token -Key (New-Key) -IfMatch '"0"'
    if (-not $pub.Ok) { throw "publish bom failed: $($pub.Reason)" }
    return $bomId
}

function New-Order([string]$token, [long]$projectId, [long]$productId, [long]$versionId, [long]$bomId) {
    $orderPath = "/api/projects/$projectId/hardware-products/$productId/versions/$versionId/fabrication-orders"
    $order = W -Method POST -Path $orderPath -Token $token -Key (New-Key) -Body @{
        orderNo = "FO-W51F"; bomId = $bomId; fabricatedAt = "2026-01-01T00:00:00Z";
        supplier = "W51F Fab"; quantity = 1; attachmentIds = @()
    }
    if (-not $order.Ok) { throw "create order failed: $($order.Reason)" }
    $orderId = [long]$order.Data.id
    $confirmed = W -Method POST -Path "$orderPath/$orderId/confirm" -Token $token -Key (New-Key) -IfMatch '"0"'
    if (-not $confirmed.Ok) { throw "confirm order failed: $($confirmed.Reason)" }
    return $orderId
}

$login = Api -Method POST -Path "/usnhub/user/login" -Body @{ memberId = $AdminMemberId; password = $AdminPassword }
if (-not $login.Ok) { throw "login failed" }
$token = $login.Data.token

$suffix = [guid]::NewGuid().ToString("N").Substring(0, 4).ToUpperInvariant()
$projectId = New-Project $token $suffix
$productId = New-Product $token $projectId "CTRL-W51F"
$versionId = New-Version $token $projectId $productId
Publish-Version $token $projectId $productId $versionId
Link-Version $token $projectId $versionId
$bomId = Publish-Bom $token $projectId $productId $versionId $ComponentId
$orderId = New-Order $token $projectId $productId $versionId $bomId

$rulePath = "/api/projects/$projectId/hardware-products/$productId/versions/$versionId/serial-rule"
$rule = W -Method PUT -Path $rulePath -Token $token -Key (New-Key) -IfNoneMatch "*" -Body @{ prefix = "FJ-"; digits = 4; mode = "RANGE" }
if (-not $rule.Ok) { throw "create rule failed: $($rule.Reason)" }

$batchPath = "/api/projects/$projectId/hardware-products/$productId/versions/$versionId/fabrication-orders/$orderId/batches"
$key = New-Key
$batch = W -Method POST -Path $batchPath -Token $token -Key $key -Body @{ batchNo = "F1"; quantity = 1; start = 1; ruleVersion = 0 }

Write-Host ("fault injection batch status={0} reason={1}" -f $batch.Code, $batch.Reason)

$orderAfter = Api -Method GET -Path "/api/projects/$projectId/hardware-products/$productId/versions/$versionId/fabrication-orders/$orderId" -Token $token
$ruleAfter = Api -Method GET -Path $rulePath -Token $token
$batches = Api -Method GET -Path "/api/projects/$projectId/hardware-products/$productId/versions/$versionId/fabrication-orders/$orderId/batches" -Token $token

$c1 = ($batch.Code -eq 500 -and $batch.Reason -eq "FABRICATION_TRANSACTION_FAILED")
$c2 = ($orderAfter.Ok -and $orderAfter.Data.producedQuantity -eq 0)
$c3 = ($ruleAfter.Ok -and $ruleAfter.Data.locked -eq $false)
$c4 = ($batches.Ok -and @($batches.Data).Count -eq 0)
$rollbackOk = ($c1 -and $c2 -and $c3 -and $c4)

Write-Host ("rollback verified={0} orderProduced={1} ruleLocked={2} batches={3}" -f
    $rollbackOk, $orderAfter.Data.producedQuantity, $ruleAfter.Data.locked, @($batches.Data).Count)
Write-Host ("checks status={0} order={1} rule={2} batches={3}" -f $c1, $c2, $c3, $c4)

if (-not $rollbackOk) { throw "fault injection rollback verification failed" }
Write-Host "FAULT_INJECTION_PASS idempotencyKey=$key projectId=$projectId productId=$productId versionId=$versionId orderId=$orderId"
