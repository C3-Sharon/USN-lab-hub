param(
    [string]$BaseUrl = "http://127.0.0.1:8080",
    [string]$AdminMemberId = "admin",
    [string]$AdminPassword = "admin123",
    [string]$MemberMemberId = "20260001",
    [string]$MemberPassword = "20260001",
    [string]$OutsiderMemberId = "unrelated001",
    [string]$OutsiderPassword = "admin123",
    [long]$ProjectId = 1
)

$ErrorActionPreference = "Stop"
$script:Pass = 0
$script:Fail = 0
$script:Failures = @()

function New-Key {
    return [guid]::NewGuid().ToString()
}

function Record([string]$name, [bool]$ok, [string]$detail) {
    if ($ok) { $script:Pass++ } else { $script:Fail++; $script:Failures += "$name :: $detail" }
    $mark = if ($ok) { "PASS" } else { "FAIL" }
    Write-Host "[$mark] $name $detail"
}

function Build-Headers([string]$Token, [hashtable]$Extra) {
    $headers = @{}
    if ($Token) { $headers["Authorization"] = "Bearer $Token" }
    foreach ($k in $Extra.Keys) { $headers[$k] = $Extra[$k] }
    return $headers
}

function Parse-Error([System.Management.Automation.ErrorRecord]$err) {
    $status = $err.Exception.Response.StatusCode.value__
    $reason = ""
    $msg = $err.Exception.Message
    $data = $null
    if ($err.ErrorDetails.Message) {
        try {
            $p = $err.ErrorDetails.Message | ConvertFrom-Json
            $reason = $p.reason
            $msg = $p.msg
            $data = $p.data
        } catch { }
    }
    return @{ HttpStatus = $status; Reason = $reason; Message = $msg; Data = $data }
}

function Invoke-Captured {
    param([string]$Method, [string]$Path, [string]$Token, $Body, [hashtable]$Extra = @{})
    $headers = Build-Headers -Token $Token -Extra $Extra
    try {
        $params = @{ Uri = "$BaseUrl$Path"; Method = $Method; Headers = $headers; TimeoutSec = 15 }
        if ($Body -ne $null) { $params.ContentType = "application/json"; $params.Body = $Body }
        $resp = Invoke-RestMethod @params
        return @{ Ok = $true; Code = $resp.code; Data = $resp.data }
    } catch {
        $e = Parse-Error $_
        return @{ Ok = $false; Code = $e.HttpStatus; Reason = $e.Reason; Message = $e.Message; Data = $e.Data }
    }
}

function Invoke-Multipart {
    param([string]$Path, [string]$Token, [string]$FilePath, [string]$ContentType, [hashtable]$Extra = @{})
    $args = @("-s", "-w", "`n__CURL_STATUS__%{http_code}", "-X", "POST", "$BaseUrl$Path")
    if ($Token) { $args += @("-H", "Authorization: Bearer $Token") }
    foreach ($k in $Extra.Keys) { $args += @("-H", "$k`:$($Extra[$k])") }
    $args += @("-F", "file=@$FilePath;type=$ContentType")
    try {
        $raw = & curl.exe @args
        $text = $raw -join "`n"
        $statusMatch = [regex]::Match($text, '__CURL_STATUS__(\d{3})\s*$')
        $status = if ($statusMatch.Success) { [int]$statusMatch.Groups[1].Value } else { 0 }
        $json = $text.Substring(0, $statusMatch.Index)
        if ($status -ge 200 -and $status -lt 300) {
            $parsed = $json | ConvertFrom-Json
            return @{ Ok = $true; Code = $parsed.code; Data = $parsed.data }
        }
        $reason = ""; $msg = ""
        try { $p = $json | ConvertFrom-Json; $reason = $p.reason; $msg = $p.msg } catch { }
        return @{ Ok = $false; Code = $status; Reason = $reason; Message = $msg }
    } catch {
        return @{ Ok = $false; Code = 0; Reason = "CURL_FAILED"; Message = $_.Exception.Message }
    }
}

function Login([string]$memberId, [string]$password) {
    $body = @{ memberId = $memberId; password = $password } | ConvertTo-Json
    $r = Invoke-Captured -Method "POST" -Path "/usnhub/user/login" -Token "" -Body $body
    if (-not $r.Ok) { throw "login failed: $($r.Message)" }
    return $r.Data
}

function Assert-Err([hashtable]$result, [int]$status, [string]$reason) {
    if ($result.Ok) { return $false }
    if ($result.Code -ne $status) { return $false }
    if ($reason -ne "" -and $result.Reason -ne $reason) { return $false }
    return $true
}

Write-Host "== W49 hardware real integration =="
Write-Host "base=$BaseUrl project=$ProjectId"

$admin = Login -memberId $AdminMemberId -password $AdminPassword
$member = Login -memberId $MemberMemberId -password $MemberPassword
$outsider = Login -memberId $OutsiderMemberId -password $OutsiderPassword
Record "login" ($admin.token -and $member.token -and $outsider.token) "admin=$($admin.user.id) member=$($member.user.id) outsider=$($outsider.user.id)"

# Ensure 20260001 is a MEMBER of the project (already-member counts as ok).
$memberAdd = @{ memberId = $MemberMemberId; projectRole = "MEMBER" } | ConvertTo-Json
$seed = Invoke-Captured -Method "POST" -Path "/api/projects/$ProjectId/members" -Token $admin.token -Body $memberAdd
$seedOk = $seed.Ok -or ($seed.Code -eq 409)
Record "seed member" $seedOk "status=$($seed.Code) reason=$($seed.Reason)"

# 1. Empty list then create product.
$products = Invoke-Captured -Method "GET" -Path "/api/projects/$ProjectId/hardware-products" -Token $admin.token
$initialCount = @($products.Data).Count
Record "step1 empty list" ($products.Ok -and $initialCount -eq 0) "count=$initialCount"

$createBody = @{ code = "CTRL-1"; name = "Controller"; category = "ControlBoard"; ownerId = 1 } | ConvertTo-Json
$product = Invoke-Captured -Method "POST" -Path "/api/projects/$ProjectId/hardware-products" -Token $admin.token -Body $createBody -Extra @{ "Idempotency-Key" = (New-Key) }
$productId = $product.Data.id
Record "step1 create product" ($product.Ok -and $product.Data.status -eq "ACTIVE") "id=$productId version=$($product.Data.version)"

# Duplicate code -> 409 DUPLICATE.
$dup = Invoke-Captured -Method "POST" -Path "/api/projects/$ProjectId/hardware-products" -Token $admin.token -Body $createBody -Extra @{ "Idempotency-Key" = (New-Key) }
Record "step5 duplicate code" (Assert-Err $dup 409 "DUPLICATE") "status=$($dup.Code) reason=$($dup.Reason)"

# 2. Create version draft.
$versionBody = @{ versionNo = "V1.0" } | ConvertTo-Json
$version = Invoke-Captured -Method "POST" -Path "/api/projects/$ProjectId/hardware-products/$productId/versions" -Token $admin.token -Body $versionBody -Extra @{ "Idempotency-Key" = (New-Key) }
$versionId = $version.Data.id
$versionVersion = $version.Data.version
Record "step2 create version" ($version.Ok -and $version.Data.status -eq "DRAFT") "id=$versionId version=$versionVersion"

# Upload PCB attachment with If-Match.
$pdfPath = Join-Path $env:TEMP "w49-board-$([guid]::NewGuid().ToString()).pdf"
$pdfBytes = [System.Text.Encoding]::ASCII.GetBytes("%PDF-1.4`n1 0 obj`n<< /Type /Catalog /Pages 2 0 R >>`nendobj`n2 0 obj`n<< /Type /Pages /Kids [] /Count 0 >>`nendobj`ntrailer`n<< /Root 1 0 R >>`n%%EOF")
[System.IO.File]::WriteAllBytes($pdfPath, $pdfBytes)
$upload = Invoke-Multipart -Path "/api/projects/$ProjectId/hardware-products/$productId/versions/$versionId/attachments?kind=PCB" -Token $admin.token -FilePath $pdfPath -ContentType "application/pdf" -Extra @{ "Idempotency-Key" = (New-Key); "If-Match" = "`"$versionVersion`"" }
Remove-Item $pdfPath -Force -ErrorAction SilentlyContinue
$mediaId = if ($upload.Ok -and $upload.Data.attachments.Count -gt 0) { $upload.Data.attachments[0].mediaId } else { 0 }
$sha = if ($upload.Ok -and $upload.Data.attachments.Count -gt 0) { $upload.Data.attachments[0].sha256 } else { "" }
if ($upload.Ok) { $versionVersion = $upload.Data.version }
$shaShort = if ($sha.Length -ge 8) { $sha.Substring(0, 8) } else { $sha }
Record "step2 upload attachment" ($upload.Ok -and $mediaId -gt 0 -and $sha -match '^[0-9a-f]{64}$') "mediaId=$mediaId sha=$shaShort... newVersion=$versionVersion err=$($upload.Reason)"

# Publish with If-Match.
$publish = Invoke-Captured -Method "POST" -Path "/api/projects/$ProjectId/hardware-products/$productId/versions/$versionId/publish" -Token $admin.token -Body $null -Extra @{ "Idempotency-Key" = (New-Key); "If-Match" = "`"$versionVersion`"" }
if ($publish.Ok) { $versionVersion = $publish.Data.version }
Record "step2 publish" ($publish.Ok -and $publish.Data.status -eq "PUBLISHED") "status=$($publish.Data.status) version=$versionVersion err=$($publish.Reason)"

# Re-download attachment and verify SHA-256 matches.
$downloadPath = Join-Path $env:TEMP "w49-download-$([guid]::NewGuid().ToString()).bin"
$downloadHeaders = @()
if ($admin.token) { $downloadHeaders += @("-H", "Authorization: Bearer $($admin.token)") }
& curl.exe -s -o $downloadPath "$BaseUrl/api/projects/$ProjectId/hardware-products/$productId/versions/$versionId/attachments/$mediaId" @downloadHeaders
$downloadSha = ""
if (Test-Path $downloadPath) {
    $downloadBytes = [System.IO.File]::ReadAllBytes($downloadPath)
    $downloadSha = [System.BitConverter]::ToString([System.Security.Cryptography.SHA256]::HashData($downloadBytes)).Replace("-", "").ToLowerInvariant()
    Remove-Item $downloadPath -Force -ErrorAction SilentlyContinue
}
Record "step2 download hash" ($downloadSha -eq $sha) "downloadSha=$($downloadSha.Substring(0, [Math]::Min(8, $downloadSha.Length)))... match=$($downloadSha -eq $sha)"

# Delete attachment after publish -> 409 IMMUTABLE.
$immutable = Invoke-Captured -Method "DELETE" -Path "/api/projects/$ProjectId/hardware-products/$productId/versions/$versionId/attachments/$mediaId" -Token $admin.token -Body $null -Extra @{ "Idempotency-Key" = (New-Key); "If-Match" = "`"$versionVersion`"" }
Record "step2 immutable delete" (Assert-Err $immutable 409 "IMMUTABLE") "status=$($immutable.Code) reason=$($immutable.Reason)"

# 3. Link version, replay same key, duplicate with new key.
$linkBody = @{ hardwareVersionId = $versionId } | ConvertTo-Json
$linkKey = New-Key
$link = Invoke-Captured -Method "POST" -Path "/api/projects/$ProjectId/hardware-versions" -Token $admin.token -Body $linkBody -Extra @{ "Idempotency-Key" = $linkKey }
$replay = Invoke-Captured -Method "POST" -Path "/api/projects/$ProjectId/hardware-versions" -Token $admin.token -Body $linkBody -Extra @{ "Idempotency-Key" = $linkKey }
$dupLink = Invoke-Captured -Method "POST" -Path "/api/projects/$ProjectId/hardware-versions" -Token $admin.token -Body $linkBody -Extra @{ "Idempotency-Key" = (New-Key) }
Record "step3 link replay" ($link.Ok -and $replay.Ok -and $link.Data.id -eq $replay.Data.id -and $replay.Data.idempotentReplay -eq $true) "linkId=$($link.Data.id) replay=$($replay.Data.idempotentReplay)"
Record "step3 link duplicate" (Assert-Err $dupLink 409 "DUPLICATE") "status=$($dupLink.Code) reason=$($dupLink.Reason)"

# 5. Negative matrix.
$noAuth = Invoke-Captured -Method "GET" -Path "/api/projects/$ProjectId/hardware-products" -Token ""
$memberPublish = Invoke-Captured -Method "POST" -Path "/api/projects/$ProjectId/hardware-products/$productId/versions/$versionId/publish" -Token $member.token -Body $null -Extra @{ "Idempotency-Key" = (New-Key); "If-Match" = "`"$versionVersion`"" }
$outsiderRead = Invoke-Captured -Method "GET" -Path "/api/projects/$ProjectId/hardware-products/$productId" -Token $outsider.token
$missingKey = Invoke-Captured -Method "POST" -Path "/api/projects/$ProjectId/hardware-products" -Token $admin.token -Body (@{ code = "CTRL-2"; name = "x"; category = "c"; ownerId = 1 } | ConvertTo-Json)
$staleMatch = Invoke-Captured -Method "POST" -Path "/api/projects/$ProjectId/hardware-products/$productId/archive" -Token $admin.token -Body $null -Extra @{ "Idempotency-Key" = (New-Key); "If-Match" = "`"999`"" }
Record "step5 no auth 401" (Assert-Err $noAuth 401 "") "status=$($noAuth.Code)"
Record "step5 member publish 403" (Assert-Err $memberPublish 403 "") "status=$($memberPublish.Code) reason=$($memberPublish.Reason)"
Record "step5 outsider read 404" (Assert-Err $outsiderRead 404 "") "status=$($outsiderRead.Code) reason=$($outsiderRead.Reason)"
Record "step5 missing key 400" (Assert-Err $missingKey 400 "") "status=$($missingKey.Code) reason=$($missingKey.Reason)"
Record "step5 stale If-Match" (Assert-Err $staleMatch 409 "STALE_VERSION") "status=$($staleMatch.Code) reason=$($staleMatch.Reason)"

# Archive product with correct If-Match, then writing is blocked.
$fresh = Invoke-Captured -Method "GET" -Path "/api/projects/$ProjectId/hardware-products/$productId" -Token $admin.token
$productVersion = $fresh.Data.version
$archive = Invoke-Captured -Method "POST" -Path "/api/projects/$ProjectId/hardware-products/$productId/archive" -Token $admin.token -Body $null -Extra @{ "Idempotency-Key" = (New-Key); "If-Match" = "`"$productVersion`"" }
Record "step5 archive" ($archive.Ok -and $archive.Data.status -eq "ARCHIVED") "status=$($archive.Data.status) err=$($archive.Reason)"

Write-Host ""
Write-Host "W49 HARDWARE REAL INTEGRATION: pass=$($script:Pass) fail=$($script:Fail)"
if ($script:Fail -gt 0) {
    Write-Host "FAILED: $($script:Failures -join ' | ')"
    exit 1
}
Write-Host "W49 HARDWARE REAL INTEGRATION PASSED"
