param(
    [string]$BaseUrl = "http://127.0.0.1:8082",
    [string]$AdminMemberId = "admin",
    [string]$AdminPassword = "admin123",
    [string]$MemberMemberId = "member003",
    [string]$OutsiderMemberId = "outsider001",
    [long]$ComponentId = 1
)

$ErrorActionPreference = "Stop"
$script:Pass = 0
$script:Fail = 0
$script:Failures = @()

function New-Key { return [guid]::NewGuid().ToString() }

function Record([string]$name, [bool]$ok, [string]$detail) {
    if ($ok) { $script:Pass++ } else { $script:Fail++; $script:Failures += "$name :: $detail" }
    Write-Host ("[{0}] {1} {2}" -f $(if ($ok) { "PASS" } else { "FAIL" }), $name, $detail)
}

function Invoke-Api {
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
        $reason = ""; $data = $null; $raw = $null
        if ($_.ErrorDetails.Message) {
            $raw = $_.ErrorDetails.Message
        } elseif ($_.Exception.Response -and $_.Exception.Response.GetResponseStream) {
            $stream = $_.Exception.Response.GetResponseStream()
            if ($stream) {
                $reader = New-Object System.IO.StreamReader($stream)
                try { $raw = $reader.ReadToEnd() } finally { $reader.Dispose() }
            }
        }
        if ($raw) {
            try {
                $p = $raw | ConvertFrom-Json
                $reason = $p.reason
                $data = $p.data
            } catch { }
        }
        return @{ Ok = $false; Code = $status; Reason = $reason; Data = $data }
    }
}

function Write-Api {
    param([string]$Method, [string]$Path, [string]$Token, $Body,
          [string]$Key, [string]$IfMatch, [string]$IfNoneMatch)
    $extra = @{}
    if ($Key) { $extra["Idempotency-Key"] = $Key }
    if ($IfMatch) { $extra["If-Match"] = $IfMatch }
    if ($IfNoneMatch) { $extra["If-None-Match"] = $IfNoneMatch }
    return Invoke-Api -Method $Method -Path $Path -Token $Token -Body $Body -Extra $extra
}

function Assert-Err([hashtable]$r, [int]$status, [string]$reason) {
    if ($r.Ok) { return $false }
    if ($r.Code -ne $status) { return $false }
    if ($reason -ne "" -and $r.Reason -ne $reason) { return $false }
    return $true
}

function Login([string]$memberId) {
    $r = Invoke-Api -Method POST -Path "/usnhub/user/login" -Body @{ memberId = $memberId; password = $AdminPassword }
    if (-not $r.Ok) { throw "login failed for $memberId" }
    return $r.Data
}

function New-Project([string]$token, [string]$suffix) {
    $r = Invoke-Api -Method POST -Path "/api/projects" -Token $token -Body @{ code = "W51-$suffix"; name = "W51 $suffix" }
    if (-not $r.Ok) { throw "create project failed" }
    return [long]$r.Data.id
}

function New-Product([string]$token, [long]$projectId, [string]$code) {
    $path = "/api/projects/$projectId/hardware-products"
    $r = Write-Api -Method POST -Path $path -Token $token -Key (New-Key) -Body @{ code = $code; name = "W51 Board"; category = "ControlBoard"; ownerId = 1 }
    if (-not $r.Ok) { throw "create product failed: $($r.Reason)" }
    return [long]$r.Data.id
}

function New-Version([string]$token, [long]$projectId, [long]$productId) {
    $path = "/api/projects/$projectId/hardware-products/$productId/versions"
    $r = Write-Api -Method POST -Path $path -Token $token -Key (New-Key) -Body @{ versionNo = "V1.0" }
    if (-not $r.Ok) { throw "create version failed" }
    return [long]$r.Data.id
}

function Publish-Version([string]$token, [long]$projectId, [long]$productId, [long]$versionId, [long]$version) {
    $path = "/api/projects/$projectId/hardware-products/$productId/versions/$versionId/publish"
    return Write-Api -Method POST -Path $path -Token $token -Key (New-Key) -IfMatch ('"{0}"' -f $version)
}

function Link-Version([string]$token, [long]$projectId, [long]$versionId) {
    $path = "/api/projects/$projectId/hardware-versions"
    return Write-Api -Method POST -Path $path -Token $token -Key (New-Key) -Body @{ hardwareVersionId = $versionId }
}

function Publish-Bom([string]$token, [long]$projectId, [long]$productId, [long]$versionId, [long]$componentId) {
    $bomPath = "/api/projects/$projectId/hardware-products/$productId/versions/$versionId/boms"
    $bom = Write-Api -Method POST -Path $bomPath -Token $token -Key (New-Key) -Body @{ bomVersion = "B1"; lines = @(@{ componentId = $componentId; quantity = 2; unit = "PCS" }) }
    if (-not $bom.Ok) { throw "create bom failed: $($bom.Reason)" }
    $bomId = [long]$bom.Data.id
    $published = Write-Api -Method POST -Path "$bomPath/$bomId/publish" -Token $token -Key (New-Key) -IfMatch '"0"'
    if (-not $published.Ok) { throw "publish bom failed: $($published.Reason)" }
    return $bomId
}

function New-OrderedOrder([string]$token, [long]$projectId, [long]$productId, [long]$versionId,
                           [long]$bomId, [int]$quantity, [string]$orderNo) {
    $orderPath = "/api/projects/$projectId/hardware-products/$productId/versions/$versionId/fabrication-orders"
    $order = Write-Api -Method POST -Path $orderPath -Token $token -Key (New-Key) -Body @{
        orderNo = $orderNo; bomId = $bomId; fabricatedAt = "2026-01-01T00:00:00Z";
        supplier = "W51 Fab"; quantity = $quantity; attachmentIds = @()
    }
    if (-not $order.Ok) { throw "create order failed: $($order.Reason)" }
    $orderId = [long]$order.Data.id
    $confirmed = Write-Api -Method POST -Path "$orderPath/$orderId/confirm" -Token $token -Key (New-Key) -IfMatch '"0"'
    if (-not $confirmed.Ok) { throw "confirm order failed: $($confirmed.Reason)" }
    return $orderId
}

Write-Host "== W51 BOM fabrication real MySQL integration =="
Write-Host "base=$BaseUrl component=$ComponentId"

$admin = Login $AdminMemberId
$member = Login $MemberMemberId
$outsider = Login $OutsiderMemberId
Record "login" ($admin.token -and $member.token -and $outsider.token) "admin=$($admin.user.id) member=$($member.user.id) outsider=$($outsider.user.id)"

# ---- Group 1: error matrix and permissions ----
$projectId = New-Project $admin.token "MAIN"
$memberAdd = Write-Api -Method POST -Path "/api/projects/$projectId/members" -Token $admin.token -Body @{ memberId = $MemberMemberId; projectRole = "MEMBER" }
Record "g1 add member" ($memberAdd.Ok -or $memberAdd.Code -eq 409) "status=$($memberAdd.Code)"

$noAuth = Invoke-Api -Method GET -Path "/api/projects/$projectId/hardware-products"
Record "g1 unauthenticated 401" (Assert-Err $noAuth 401 "") "status=$($noAuth.Code)"

$outsiderRead = Invoke-Api -Method GET -Path "/api/projects/$projectId/hardware-products" -Token $outsider.token
Record "g1 outsider 404" (Assert-Err $outsiderRead 404 "") "status=$($outsiderRead.Code)"

$memberRead = Invoke-Api -Method GET -Path "/api/projects/$projectId/hardware-products" -Token $member.token
Record "g1 member read 200" ($memberRead.Ok) "status=$($memberRead.Code)"

# ---- Group 2: full traceability main chain ----
$productId = New-Product $admin.token $projectId "CTRL-W51-A"
$versionId = New-Version $admin.token $projectId $productId
$published = Publish-Version $admin.token $projectId $productId $versionId 0
Record "g2 publish version" ($published.Ok -and $published.Data.status -eq "PUBLISHED") "status=$($published.Data.status)"
$link = Link-Version $admin.token $projectId $versionId
Record "g2 link version" ($link.Ok) "linkId=$($link.Data.id)"
$bomId = Publish-Bom $admin.token $projectId $productId $versionId $ComponentId
$orderId = New-OrderedOrder $admin.token $projectId $productId $versionId $bomId 2 "FO-W51-A"

$rulePath = "/api/projects/$projectId/hardware-products/$productId/versions/$versionId/serial-rule"
$rule = Write-Api -Method PUT -Path $rulePath -Token $admin.token -Key (New-Key) -IfNoneMatch "*" -Body @{ prefix = "SN-"; digits = 4; mode = "RANGE" }
Record "g2 create rule" ($rule.Ok -and [long]$rule.Data.version -eq 0) "ruleId=$($rule.Data.id) status=$($rule.Code)"

$batchPath = "/api/projects/$projectId/hardware-products/$productId/versions/$versionId/fabrication-orders/$orderId/batches"
$pseudo = Write-Api -Method POST -Path $batchPath -Token $admin.token -Key (New-Key) -Body @{ batchNo = "BAD"; quantity = 1; start = 8; ruleVersion = 0; serials = @("X") }
Record "g2 pseudo field 400" (Assert-Err $pseudo 400 "INVALID_PARAMETER") "status=$($pseudo.Code) reason=$($pseudo.Reason)"

$batch = Write-Api -Method POST -Path $batchPath -Token $admin.token -Key (New-Key) -Body @{ batchNo = "P1"; quantity = 2; start = 8; ruleVersion = 0 }
Record "g2 range batch" ($batch.Ok -and $batch.Data.status -eq "RECORDED" -and $batch.Data.serials.Count -eq 2) "serials=$($batch.Data.serials -join ',')"
Record "g2 serials" ($batch.Data.serials[0] -eq "SN-0008" -and $batch.Data.serials[1] -eq "SN-0009") "serials=$($batch.Data.serials -join ',')"

$orderAfter = Invoke-Api -Method GET -Path "/api/projects/$projectId/hardware-products/$productId/versions/$versionId/fabrication-orders/$orderId" -Token $admin.token
Record "g2 order completed" ($orderAfter.Ok -and $orderAfter.Data.status -eq "COMPLETED" -and $orderAfter.Data.producedQuantity -eq 2) "status=$($orderAfter.Data.status) produced=$($orderAfter.Data.producedQuantity)"

$ruleAfter = Invoke-Api -Method GET -Path $rulePath -Token $admin.token
Record "g2 rule locked" ($ruleAfter.Ok -and $ruleAfter.Data.locked -eq $true) "locked=$($ruleAfter.Data.locked) version=$($ruleAfter.Data.version)"

# ---- Group 3: LIST, stale rule version, immutable and over-quantity ----
$productB = New-Product $admin.token $projectId "CTRL-W51-B"
$versionB = New-Version $admin.token $projectId $productB
$pubB = Publish-Version $admin.token $projectId $productB $versionB 0
$linkB = Link-Version $admin.token $projectId $versionB
$bomB = Publish-Bom $admin.token $projectId $productB $versionB $ComponentId
$orderB = New-OrderedOrder $admin.token $projectId $productB $versionB $bomB 2 "FO-W51-B"

$rulePathB = "/api/projects/$projectId/hardware-products/$productB/versions/$versionB/serial-rule"
$ruleB = Write-Api -Method PUT -Path $rulePathB -Token $admin.token -Key (New-Key) -IfNoneMatch "*" -Body @{ prefix = "LN-"; digits = 4; mode = "LIST" }
$ruleBUpd = Write-Api -Method PUT -Path $rulePathB -Token $admin.token -Key (New-Key) -IfMatch '"0"' -Body @{ prefix = "LN-"; digits = 4; mode = "LIST" }
Record "g3 rule update v1" ($ruleBUpd.Ok -and [long]$ruleBUpd.Data.version -eq 1) "version=$($ruleBUpd.Data.version)"

$batchPathB = "/api/projects/$projectId/hardware-products/$productB/versions/$versionB/fabrication-orders/$orderB/batches"
$stale = Write-Api -Method POST -Path $batchPathB -Token $admin.token -Key (New-Key) -Body @{ batchNo = "P2"; quantity = 2; numbers = @(12, 8); ruleVersion = 0 }
Record "g3 stale ruleVersion 409" (Assert-Err $stale 409 "STALE_VERSION") "status=$($stale.Code) reason=$($stale.Reason)"

$listBatch = Write-Api -Method POST -Path $batchPathB -Token $admin.token -Key (New-Key) -Body @{ batchNo = "P3"; quantity = 2; numbers = @(12, 8); ruleVersion = 1 }
Record "g3 list order preserved" ($listBatch.Ok -and $listBatch.Data.serials[0] -eq "LN-0012" -and $listBatch.Data.serials[1] -eq "LN-0008") "serials=$($listBatch.Data.serials -join ',')"

$immutable = Write-Api -Method PUT -Path $rulePathB -Token $admin.token -Key (New-Key) -IfMatch '"2"' -Body @{ prefix = "LN-"; digits = 5; mode = "LIST" }
Record "g3 locked rule immutable" (Assert-Err $immutable 409 "IMMUTABLE") "status=$($immutable.Code) reason=$($immutable.Reason)"

$orderC = New-OrderedOrder $admin.token $projectId $productB $versionB $bomB 1 "FO-W51-C"
$batchPathC = "/api/projects/$projectId/hardware-products/$productB/versions/$versionB/fabrication-orders/$orderC/batches"
$over = Write-Api -Method POST -Path $batchPathC -Token $admin.token -Key (New-Key) -Body @{ batchNo = "P4"; quantity = 2; numbers = @(20, 21); ruleVersion = 2 }
Record "g3 over quantity 409" (Assert-Err $over 409 "QUANTITY_EXCEEDED") "status=$($over.Code) reason=$($over.Reason)"

# ---- Group 4: concurrent allocation exactly one winner ----
$productD = New-Product $admin.token $projectId "CTRL-W51-D"
$versionD = New-Version $admin.token $projectId $productD
$pubD = Publish-Version $admin.token $projectId $productD $versionD 0
$linkD = Link-Version $admin.token $projectId $versionD
$bomD = Publish-Bom $admin.token $projectId $productD $versionD $ComponentId
$orderD = New-OrderedOrder $admin.token $projectId $productD $versionD $bomD 2 "FO-W51-D"
$rulePathD = "/api/projects/$projectId/hardware-products/$productD/versions/$versionD/serial-rule"
$ruleD = Write-Api -Method PUT -Path $rulePathD -Token $admin.token -Key (New-Key) -IfNoneMatch "*" -Body @{ prefix = "CN-"; digits = 4; mode = "RANGE" }
$batchPathD = "/api/projects/$projectId/hardware-products/$productD/versions/$versionD/fabrication-orders/$orderD/batches"

Add-Type -AssemblyName System.Net.Http
$client = New-Object System.Net.Http.HttpClient
$client.BaseAddress = New-Object System.Uri($BaseUrl)
function New-BatchRequest([string]$token, [string]$key, [string]$batchNo) {
    $req = New-Object System.Net.Http.HttpRequestMessage
    $req.Method = [System.Net.Http.HttpMethod]::Post
    $req.RequestUri = New-Object System.Uri($batchPathD, [System.UriKind]::Relative)
    $req.Headers.Add("Authorization", "Bearer $token")
    $req.Headers.Add("Idempotency-Key", $key)
    $req.Content = New-Object System.Net.Http.StringContent((@{ batchNo = $batchNo; quantity = 1; start = 8; ruleVersion = 0 } | ConvertTo-Json), [System.Text.Encoding]::UTF8, "application/json")
    return $req
}
$task1 = $client.SendAsync((New-BatchRequest $admin.token (New-Key) "C1"))
$task2 = $client.SendAsync((New-BatchRequest $admin.token (New-Key) "C2"))
[System.Threading.Tasks.Task]::WaitAll($task1, $task2)
$code1 = [int]$task1.Result.StatusCode
$code2 = [int]$task2.Result.StatusCode
$client.Dispose()
$oneOk = ($code1 -ge 200 -and $code1 -lt 300)
$twoOk = ($code2 -ge 200 -and $code2 -lt 300)
Record "g4 exactly one winner" ($oneOk -xor $twoOk) "c1=$code1 c2=$code2"
$loser = if ($oneOk) { $code2 } else { $code1 }
Record "g4 loser 409" ($loser -eq 409) "loser=$loser"
$orderAfterD = Invoke-Api -Method GET -Path "/api/projects/$projectId/hardware-products/$productD/versions/$versionD/fabrication-orders/$orderD" -Token $admin.token
Record "g4 produced one" ($orderAfterD.Ok -and $orderAfterD.Data.producedQuantity -eq 1 -and $orderAfterD.Data.status -eq "ORDERED") "produced=$($orderAfterD.Data.producedQuantity)"

# ---- Group 5: idempotent replay and key reuse ----
$productE = New-Product $admin.token $projectId "CTRL-W51-E"
$versionE = New-Version $admin.token $projectId $productE
$pubE = Publish-Version $admin.token $projectId $productE $versionE 0
$linkE = Link-Version $admin.token $projectId $versionE
$bomE = Publish-Bom $admin.token $projectId $productE $versionE $ComponentId
$orderPathE = "/api/projects/$projectId/hardware-products/$productE/versions/$versionE/fabrication-orders"
$orderBodyE = @{ orderNo = "FO-W51-E"; bomId = $bomE; fabricatedAt = "2026-01-01T00:00:00Z"; supplier = "W51 Fab"; quantity = 1; attachmentIds = @() }
$keyE = New-Key
$orderE1 = Write-Api -Method POST -Path $orderPathE -Token $admin.token -Key $keyE -Body $orderBodyE
$orderE2 = Write-Api -Method POST -Path $orderPathE -Token $admin.token -Key $keyE -Body $orderBodyE
Record "g5 idempotent replay" ($orderE1.Ok -and $orderE2.Ok -and $orderE1.Data.id -eq $orderE2.Data.id -and $orderE2.Data.idempotentReplay -eq $true) "id=$($orderE1.Data.id) replay=$($orderE2.Data.idempotentReplay)"
$orderBodyE2 = @{ orderNo = "FO-W51-E2"; bomId = $bomE; fabricatedAt = "2026-01-01T00:00:00Z"; supplier = "W51 Fab"; quantity = 1; attachmentIds = @() }
$reuse = Write-Api -Method POST -Path $orderPathE -Token $admin.token -Key $keyE -Body $orderBodyE2
Record "g5 same key reuse 409" (Assert-Err $reuse 409 "KEY_REUSED") "status=$($reuse.Code) reason=$($reuse.Reason)"

# ---- Group 6: missing headers ----
$missingKey = Write-Api -Method POST -Path $orderPathE -Token $admin.token -Body $orderBodyE
Record "g6 missing idempotency-key 400" (Assert-Err $missingKey 400 "INVALID_PARAMETER") "status=$($missingKey.Code) reason=$($missingKey.Reason)"

Write-Host ""
Write-Host ("RESULT pass={0} fail={1}" -f $script:Pass, $script:Fail)
if ($script:Failures.Count -gt 0) {
    Write-Host "FAILURES:"
    $script:Failures | ForEach-Object { Write-Host "  $_" }
}
if ($script:Fail -gt 0) { exit 1 }
