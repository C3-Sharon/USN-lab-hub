param(
    [string]$BaseUrl = "http://127.0.0.1:8082",
    [string]$AdminMemberId = "admin",
    [string]$KeeperAMemberId = "keeper001",
    [string]$KeeperBMemberId = "keeper002",
    [string]$MemberMemberId = "member003",
    [string]$Password = "admin123",
    [long]$ComponentId = 1,
    [long]$BatchA = 1,
    [long]$BatchB = 2,
    [long]$BatchC = 3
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

function Dec([object]$v) {
    if ($null -eq $v) { return $null }
    return [decimal]$v
}

function Invoke-Json {
    param([string]$Method, [string]$Path, [string]$Token, $Body, [hashtable]$Extra = @{})
    $headers = @{}
    if ($Token) { $headers["Authorization"] = "Bearer $Token" }
    foreach ($k in $Extra.Keys) { $headers[$k] = $Extra[$k] }
    try {
        $params = @{ Uri = "$BaseUrl$Path"; Method = $Method; Headers = $headers; TimeoutSec = 20 }
        if ($null -ne $Body) { $params.ContentType = "application/json"; $params.Body = $Body }
        $resp = Invoke-RestMethod @params
        return @{ Ok = $true; Code = [int]$resp.code; Data = $resp.data; Reason = ""; Msg = "" }
    } catch {
        $status = 0; $reason = ""; $msg = $_.Exception.Message; $data = $null
        if ($_.Exception.Response) { $status = [int]$_.Exception.Response.StatusCode.value__ }
        $raw = $null
        if ($_.ErrorDetails.Message) { $raw = $_.ErrorDetails.Message }
        elseif ($_.Exception.Response -and $_.Exception.Response.GetResponseStream) {
            $stream = $_.Exception.Response.GetResponseStream()
            if ($stream) {
                $reader = New-Object System.IO.StreamReader($stream)
                try { $raw = $reader.ReadToEnd() } finally { $reader.Dispose() }
            }
        }
        if ($raw) {
            try {
                $p = $raw | ConvertFrom-Json
                $reason = $p | Select-Object -ExpandProperty reason
                $msg = $p | Select-Object -ExpandProperty msg
                $data = $p | Select-Object -ExpandProperty data
            } catch { }
        }
        return @{ Ok = $false; Code = $status; Data = $data; Reason = $reason; Msg = $msg }
    }
}

function Login([string]$memberId) {
    $body = @{ memberId = $memberId; password = $Password } | ConvertTo-Json
    $r = Invoke-Json -Method POST -Path "/usnhub/user/login" -Body $body
    if (-not $r.Ok) { throw "login failed for $memberId" }
    return $r.Data
}

function Write-Api {
    param([string]$Method, [string]$Path, [string]$Token, $Body, [string]$Key, [string]$IfMatch)
    $extra = @{}
    if ($Key) { $extra["Idempotency-Key"] = $Key }
    if ($IfMatch) { $extra["If-Match"] = $IfMatch }
    return Invoke-Json -Method $Method -Path $Path -Token $Token -Body $Body -Extra $extra
}

function Assert-Err([hashtable]$r, [int]$status, [string]$reason) {
    if ($r.Ok) { return $false }
    if ($r.Code -ne $status) { return $false }
    if ($reason -ne "" -and $r.Reason -ne $reason) { return $false }
    return $true
}

function Create-Lines([long[]]$ids) {
    $arr = @($ids | ForEach-Object { @{ batchId = $_ } })
    return @{ lines = $arr } | ConvertTo-Json -Depth 6
}

Write-Host "== W50 stocktake real MySQL integration =="
Write-Host "base=$BaseUrl component=$ComponentId batches=$BatchA,$BatchB,$BatchC"

$admin = Login $AdminMemberId
$keeperA = Login $KeeperAMemberId
$keeperB = Login $KeeperBMemberId
$member = Login $MemberMemberId
Record "login" ($admin.token -and $keeperA.token -and $keeperB.token -and $member.token) "admin=$($admin.user.id) keepers=$($keeperA.user.id)/$($keeperB.user.id) member=$($member.user.id)"

# ---- Group 1: error matrix ----
$list0 = Invoke-Json -Method GET -Path "/api/inventory-stocktakes" -Token $admin.token
Record "g1 empty list" ($list0.Ok -and [int]$list0.Data.total -eq 0) "total=$($list0.Data.total)"

$noauth = Invoke-Json -Method GET -Path "/api/inventory-stocktakes"
Record "g1 unauthenticated 401" (Assert-Err $noauth 401 "") "status=$($noauth.Code)"

$memberList = Invoke-Json -Method GET -Path "/api/inventory-stocktakes" -Token $member.token
Record "g1 member 403" (Assert-Err $memberList 403 "") "status=$($memberList.Code)"

$missing = Write-Api -Method GET -Path "/api/inventory-stocktakes/999999" -Token $admin.token
Record "g1 not found 404" (Assert-Err $missing 404 "") "status=$($missing.Code)"

$empty = Write-Api -Method POST -Path "/api/inventory-stocktakes" -Token $keeperA.token -Body (@{ lines = @() } | ConvertTo-Json) -Key (New-Key)
Record "g1 empty lines 400" (Assert-Err $empty 400 "INVALID_PARAMETER") "status=$($empty.Code) reason=$($empty.Reason)"

$dup = Write-Api -Method POST -Path "/api/inventory-stocktakes" -Token $keeperA.token -Body (Create-Lines @($BatchA, $BatchA)) -Key (New-Key)
Record "g1 duplicate batch 400" (Assert-Err $dup 400 "INVALID_PARAMETER") "status=$($dup.Code) reason=$($dup.Reason)"

$missingBatch = Write-Api -Method POST -Path "/api/inventory-stocktakes" -Token $keeperA.token -Body (Create-Lines @(99999)) -Key (New-Key)
Record "g1 batch not found 404" (Assert-Err $missingBatch 404 "INVENTORY_BATCH_NOT_FOUND") "status=$($missingBatch.Code) reason=$($missingBatch.Reason)"

$counterField = Write-Api -Method POST -Path "/api/inventory-stocktakes" -Token $keeperA.token -Body (@{ lines = @(@{ batchId = $BatchA; counterId = 999 }) } | ConvertTo-Json) -Key (New-Key)
Record "g1 create counterId 400" (Assert-Err $counterField 400 "INVALID_PARAMETER") "status=$($counterField.Code) reason=$($counterField.Reason)"

# ---- Group 2: create/submit/reject then zero-diff approve ----
$created = Write-Api -Method POST -Path "/api/inventory-stocktakes" -Token $keeperA.token -Body (Create-Lines @($BatchA, $BatchB, $BatchC)) -Key (New-Key)
$docId = [long]$created.Data.id
Record "g2 create DRAFT v0" ($created.Ok -and $created.Data.status -eq "DRAFT" -and [long]$created.Data.version -eq 0) "id=$docId"

$detail = Invoke-Json -Method GET -Path "/api/inventory-stocktakes/$docId" -Token $keeperA.token
Record "g2 detail no cost leak" ($detail.Ok -and -not ($detail.Data.PSObject.Properties.Name -contains "unitCost")) "keys=$($detail.Data.PSObject.Properties.Name -join ',')"

$submitField = Write-Api -Method POST -Path "/api/inventory-stocktakes/$docId/submit" -Token $keeperA.token -Body (@{ lines = @(@{ batchId = $BatchA; actualQuantity = 8.000; reason = "short"; deltaQuantity = -2.000 }) } | ConvertTo-Json) -Key (New-Key) -IfMatch '"0"'
Record "g2 submit deltaQuantity 400" (Assert-Err $submitField 400 "INVALID_PARAMETER") "status=$($submitField.Code) reason=$($submitField.Reason)"

$otherSubmit = Write-Api -Method POST -Path "/api/inventory-stocktakes/$docId/submit" -Token $keeperB.token -Body (@{ lines = @(@{ batchId = $BatchA; actualQuantity = 8.000; reason = "short" }, @{ batchId = $BatchB; actualQuantity = 13.000; reason = "surplus" }, @{ batchId = $BatchC; actualQuantity = 10.000 }) } | ConvertTo-Json) -Key (New-Key) -IfMatch '"0"'
Record "g2 other submit 403" (Assert-Err $otherSubmit 403 "STOCKTAKE_OPERATION_DENIED") "status=$($otherSubmit.Code) reason=$($otherSubmit.Reason)"

$neg = Write-Api -Method POST -Path "/api/inventory-stocktakes/$docId/submit" -Token $keeperA.token -Body (@{ lines = @(@{ batchId = $BatchA; actualQuantity = -1.000; reason = "x" }, @{ batchId = $BatchB; actualQuantity = 10.000 }, @{ batchId = $BatchC; actualQuantity = 10.000 }) } | ConvertTo-Json) -Key (New-Key) -IfMatch '"0"'
Record "g2 negative actual 400" (Assert-Err $neg 400 "INVALID_PARAMETER") "status=$($neg.Code) reason=$($neg.Reason)"

$four = Write-Api -Method POST -Path "/api/inventory-stocktakes/$docId/submit" -Token $keeperA.token -Body (@{ lines = @(@{ batchId = $BatchA; actualQuantity = 8.0001; reason = "x" }, @{ batchId = $BatchB; actualQuantity = 10.000 }, @{ batchId = $BatchC; actualQuantity = 10.000 }) } | ConvertTo-Json) -Key (New-Key) -IfMatch '"0"'
Record "g2 four decimals 400" (Assert-Err $four 400 "INVALID_PARAMETER") "status=$($four.Code) reason=$($four.Reason)"

$noReason = Write-Api -Method POST -Path "/api/inventory-stocktakes/$docId/submit" -Token $keeperA.token -Body (@{ lines = @(@{ batchId = $BatchA; actualQuantity = 8.000 }, @{ batchId = $BatchB; actualQuantity = 10.000 }, @{ batchId = $BatchC; actualQuantity = 10.000 }) } | ConvertTo-Json) -Key (New-Key) -IfMatch '"0"'
Record "g2 diff no reason 400" (Assert-Err $noReason 400 "INVALID_PARAMETER") "status=$($noReason.Code) reason=$($noReason.Reason)"

$submitted = Write-Api -Method POST -Path "/api/inventory-stocktakes/$docId/submit" -Token $keeperA.token -Body (@{ lines = @(@{ batchId = $BatchA; actualQuantity = 8.000; reason = "short" }, @{ batchId = $BatchB; actualQuantity = 13.000; reason = "surplus" }, @{ batchId = $BatchC; actualQuantity = 10.000 }) } | ConvertTo-Json) -Key (New-Key) -IfMatch '"0"'
Record "g2 submit v1" ($submitted.Ok -and $submitted.Data.status -eq "PENDING_REVIEW" -and [long]$submitted.Data.version -eq 1) "status=$($submitted.Data.status)"

$reviewerField = Write-Api -Method POST -Path "/api/inventory-stocktakes/$docId/approve" -Token $admin.token -Body (@{ reviewNote = "recheck ok"; reviewerId = 999 } | ConvertTo-Json) -Key (New-Key) -IfMatch '"1"'
Record "g2 approve reviewerId 400" (Assert-Err $reviewerField 400 "INVALID_PARAMETER") "status=$($reviewerField.Code) reason=$($reviewerField.Reason)"

$afterField = Invoke-Json -Method GET -Path "/api/inventory-stocktakes/$docId" -Token $admin.token
Record "g2 approve reviewerId no write" ($afterField.Ok -and $afterField.Data.status -eq "PENDING_REVIEW" -and [long]$afterField.Data.version -eq 1 -and $null -eq $afterField.Data.reviewerId) "status=$($afterField.Data.status) version=$($afterField.Data.version) reviewer=$($afterField.Data.reviewerId)"

$selfApprove = Write-Api -Method POST -Path "/api/inventory-stocktakes/$docId/approve" -Token $keeperA.token -Body (@{ reviewNote = "self review" } | ConvertTo-Json) -Key (New-Key) -IfMatch '"1"'
Record "g2 self approve 403" (Assert-Err $selfApprove 403 "STOCKTAKE_SELF_REVIEW") "status=$($selfApprove.Code) reason=$($selfApprove.Reason)"

$rejected = Write-Api -Method POST -Path "/api/inventory-stocktakes/$docId/reject" -Token $keeperB.token -Body (@{ reviewNote = "mixed batches, recount" } | ConvertTo-Json) -Key (New-Key) -IfMatch '"1"'
Record "g2 reject v2" ($rejected.Ok -and $rejected.Data.status -eq "REJECTED" -and [long]$rejected.Data.version -eq 2) "status=$($rejected.Data.status)"

$movements = Invoke-Json -Method GET -Path "/api/inventory/movements?componentId=$ComponentId&page=1&pageSize=100" -Token $admin.token
$adjCount = @($movements.Data.list | Where-Object { $_.movementType -eq "STOCKTAKE_ADJUSTMENT" }).Count
Record "g2 reject no adjustments" ($adjCount -eq 0) "adjustments=$adjCount"

$zeroDoc = Write-Api -Method POST -Path "/api/inventory-stocktakes" -Token $keeperA.token -Body (Create-Lines @($BatchA, $BatchB, $BatchC)) -Key (New-Key)
$zeroId = [long]$zeroDoc.Data.id
$zeroSubmit = Write-Api -Method POST -Path "/api/inventory-stocktakes/$zeroId/submit" -Token $keeperA.token -Body (@{ lines = @(@{ batchId = $BatchA; actualQuantity = 10.000 }, @{ batchId = $BatchB; actualQuantity = 10.000 }, @{ batchId = $BatchC; actualQuantity = 10.000 }) } | ConvertTo-Json) -Key (New-Key) -IfMatch '"0"'
$zeroApprove = Write-Api -Method POST -Path "/api/inventory-stocktakes/$zeroId/approve" -Token $admin.token -Body (@{ reviewNote = "recheck ok" } | ConvertTo-Json) -Key (New-Key) -IfMatch '"1"'
$movements = Invoke-Json -Method GET -Path "/api/inventory/movements?componentId=$ComponentId&page=1&pageSize=100" -Token $admin.token
$adjCount = @($movements.Data.list | Where-Object { $_.movementType -eq "STOCKTAKE_ADJUSTMENT" }).Count
Record "g2 zero-diff approve" ($zeroApprove.Ok -and $zeroApprove.Data.status -eq "POSTED" -and $adjCount -eq 0) "adjustments=$adjCount"

# ---- Group 3: concurrent approve + replay + totals ----
$doc3 = Write-Api -Method POST -Path "/api/inventory-stocktakes" -Token $keeperA.token -Body (Create-Lines @($BatchA, $BatchB, $BatchC)) -Key (New-Key)
$id3 = [long]$doc3.Data.id
$sub3 = Write-Api -Method POST -Path "/api/inventory-stocktakes/$id3/submit" -Token $keeperA.token -Body (@{ lines = @(@{ batchId = $BatchA; actualQuantity = 8.000; reason = "short" }, @{ batchId = $BatchB; actualQuantity = 13.000; reason = "surplus" }, @{ batchId = $BatchC; actualQuantity = 10.000 }) } | ConvertTo-Json) -Key (New-Key) -IfMatch '"0"'
Record "g3 submit pending" ($sub3.Ok -and $sub3.Data.status -eq "PENDING_REVIEW") "id=$id3"

$keyB = New-Key
$keyAdmin = New-Key
$approvePath = "/api/inventory-stocktakes/$id3/approve"

Add-Type -AssemblyName System.Net.Http
$client = New-Object System.Net.Http.HttpClient
$client.BaseAddress = New-Object System.Uri($BaseUrl)

function New-ApproveRequest([string]$token, [string]$key) {
    $req = New-Object System.Net.Http.HttpRequestMessage
    $req.Method = [System.Net.Http.HttpMethod]::Post
    $req.RequestUri = New-Object System.Uri($approvePath, [System.UriKind]::Relative)
    $req.Headers.Add("Authorization", "Bearer $token")
    $req.Headers.Add("Idempotency-Key", $key)
    $req.Headers.Add("If-Match", '"1"')
    $req.Content = New-Object System.Net.Http.StringContent('{"reviewNote":"recheck ok"}', [System.Text.Encoding]::UTF8, "application/json")
    return $req
}

$taskB = $client.SendAsync((New-ApproveRequest $keeperB.token $keyB))
$taskAdmin = $client.SendAsync((New-ApproveRequest $admin.token $keyAdmin))
[System.Threading.Tasks.Task]::WaitAll($taskB, $taskAdmin)
$respB = $taskB.Result
$respAdmin = $taskAdmin.Result
$codeB = [int]$respB.StatusCode
$codeAdmin = [int]$respAdmin.StatusCode
$client.Dispose()

$leftOk = ($codeB -ge 200 -and $codeB -lt 300)
$rightOk = ($codeAdmin -ge 200 -and $codeAdmin -lt 300)
Record "g3 exactly one winner" ($leftOk -xor $rightOk) "keeperB=$codeB admin=$codeAdmin"

$loser = if ($leftOk) { $codeAdmin } else { $codeB }
Record "g3 loser 409" ($loser -eq 409) "loserStatus=$loser"

$winnerToken = if ($leftOk) { $keeperB.token } else { $admin.token }
$winnerKey = if ($leftOk) { $keyB } else { $keyAdmin }
$replay1 = Write-Api -Method POST -Path $approvePath -Token $winnerToken -Body (@{ reviewNote = "recheck ok" } | ConvertTo-Json) -Key $winnerKey -IfMatch '"1"'
$replay2 = Write-Api -Method POST -Path $approvePath -Token $winnerToken -Body (@{ reviewNote = "recheck ok" } | ConvertTo-Json) -Key $winnerKey -IfMatch '"1"'
Record "g3 winner replay" ($replay1.Ok -and $replay1.Data.idempotentReplay -eq $true -and $replay2.Ok -and $replay2.Data.idempotentReplay -eq $true) "replay=$($replay1.Data.idempotentReplay)"

$reuse = Write-Api -Method POST -Path $approvePath -Token $winnerToken -Body (@{ reviewNote = "changed note" } | ConvertTo-Json) -Key $winnerKey -IfMatch '"1"'
Record "g3 same key reuse 409" (Assert-Err $reuse 409 "IDEMPOTENCY_KEY_REUSED") "status=$($reuse.Code) reason=$($reuse.Reason)"

$balance = Invoke-Json -Method GET -Path "/api/inventory/components/$ComponentId" -Token $admin.token
$batches = Invoke-Json -Method GET -Path "/api/inventory/components/$ComponentId/batches?page=1&pageSize=20" -Token $admin.token
$movements = Invoke-Json -Method GET -Path "/api/inventory/movements?componentId=$ComponentId&page=1&pageSize=100" -Token $admin.token

$bA = @($batches.Data.list | Where-Object { $_.id -eq $BatchA })[0]
$bB = @($batches.Data.list | Where-Object { $_.id -eq $BatchB })[0]
$bC = @($batches.Data.list | Where-Object { $_.id -eq $BatchC })[0]
Record "g3 batch totals 8/13/10" ((Dec $bA.currentQuantity -eq 8.000) -and (Dec $bB.currentQuantity -eq 13.000) -and (Dec $bC.currentQuantity -eq 10.000)) "A=$($bA.currentQuantity) B=$($bB.currentQuantity) C=$($bC.currentQuantity)"

Record "g3 balance 31 reserved 3 available 28" ((Dec $balance.Data.onHandQuantity -eq 31.000) -and (Dec $balance.Data.reservedQuantity -eq 3.000) -and (Dec $balance.Data.availableQuantity -eq 28.000)) "onHand=$($balance.Data.onHandQuantity) reserved=$($balance.Data.reservedQuantity) available=$($balance.Data.availableQuantity)"

$adj = @($movements.Data.list | Where-Object { $_.movementType -eq "STOCKTAKE_ADJUSTMENT" } | Sort-Object batchId)
$aDelta = @($adj | Where-Object { $_.batchId -eq $BatchA })[0].quantityDelta
$bDelta = @($adj | Where-Object { $_.batchId -eq $BatchB })[0].quantityDelta
$cDelta = @($adj | Where-Object { $_.batchId -eq $BatchC }).Count
Record "g3 adjustment deltas" ((Dec $aDelta -eq -2.000) -and (Dec $bDelta -eq 3.000) -and ($cDelta -eq 0)) "A=$aDelta B=$bDelta Ccount=$cDelta"

# ---- Group 6: missing headers ----
$missingKey = Write-Api -Method POST -Path "/api/inventory-stocktakes" -Token $keeperA.token -Body (Create-Lines @($BatchA))
Record "g6 missing idempotency-key 400" (Assert-Err $missingKey 400 "INVALID_PARAMETER") "status=$($missingKey.Code) reason=$($missingKey.Reason)"

$doc6 = Write-Api -Method POST -Path "/api/inventory-stocktakes" -Token $keeperA.token -Body (Create-Lines @($BatchA)) -Key (New-Key)
$id6 = [long]$doc6.Data.id
$noIfMatch = Write-Api -Method POST -Path "/api/inventory-stocktakes/$id6/submit" -Token $keeperA.token -Body (@{ lines = @(@{ batchId = $BatchA; actualQuantity = 10.000 }) } | ConvertTo-Json) -Key (New-Key)
Record "g6 missing if-match 400" (Assert-Err $noIfMatch 400 "INVALID_PARAMETER") "status=$($noIfMatch.Code) reason=$($noIfMatch.Reason)"

Write-Host ""
Write-Host ("RESULT pass={0} fail={1}" -f $script:Pass, $script:Fail)
if ($script:Failures.Count -gt 0) {
    Write-Host "FAILURES:"
    $script:Failures | ForEach-Object { Write-Host "  $_" }
}
if ($script:Fail -gt 0) { exit 1 }
