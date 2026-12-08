#requires -Version 7.0

<#
.SYNOPSIS
    W47（M03-W04）实验室资产借用与维护唯一真实 API 验收入口。

.DESCRIPTION
    对应 docs/contracts/ASSET_LOAN_MAINTENANCE_API.md（FROZEN，2026-11-30）§13：
      1. 五账号登录（SYSTEM_ADMIN / TEACHER / STOCK_KEEPER / MEMBER / 无关 MEMBER）。
      2. 公共资产与项目资产；成员成本/来源脱敏；无关成员项目资产 404。
      3. 同一资产并发申请，只允许一条进行中借用。
      4. 申请不改变资产状态；确认交接原子进入 BORROWED；同 key 精确重放，换请求 409。
      5. BORROWED 直接维护/退役 409；交接与维护竞争只允许一方成功。
      6. 正常归还回 IN_STOCK；逾期由数据库时间派生且不生成费用（需提供既有逾期借用）。
      7. 损坏归还：借用 RETURNED、资产 MAINTENANCE、维护记录不可覆盖。
      8. 维护开始/完成回 IN_STOCK；不可修复由 SYSTEM_ADMIN 完成到 RETIRED。
      9. LOST 后禁止借用；恢复后回 IN_STOCK。
     10. D1 库存转资产只扣 1 件未预占可用量，写唯一 ASSET_CONVERSION_OUT，失败完整回滚。
     11. 图片上传/列表/主图与 ACL；成员图片读取不泄露采购字段。

    事务故障注入（D3）按测试 profile 约定使用请求头 X-USN-Test-Fault，四个取值：
      ASSET_CONVERSION_AFTER_MOVEMENT
      ASSET_HANDOVER_AFTER_ASSET_UPDATE
      ASSET_RETURN_AFTER_LOAN_UPDATE
      ASSET_MAINTENANCE_COMPLETE_AFTER_ASSET_UPDATE
    期望返回 HTTP 500 且响应 reason 属于 ASSET_TRANSACTION_FAILED / ASSET_LOAN_TRANSACTION_FAILED /
    ASSET_MAINTENANCE_TRANSACTION_FAILED，并且不留下半提交事实。

    前置条件（缺一不可）：
      - 已合入 W47 后端实现，V14→V15 已在隔离库 usn_hub_v15_test 迁移成功；
      - 测试 profile 已开启故障注入；
      - 五个账号真实存在且角色正确，另需第二个可借用成员账号；
      - 指定一个 ACTIVE 资产分类、一个成员可见项目、以及 D1 转换用的库存批次。

    本脚本不修改仓库、不写数据库；只通过真实 HTTP API 与图片上传断言事实。
    后端未实现时脚本会在第一次资产列表请求处失败，这表示 W47 尚不可验收，不得标 VERIFIED。
#>

[CmdletBinding()]
param(
    [string]$BaseUrl = "http://localhost:8080",
    [string]$AdminMemberId = "admin",
    [string]$AdminPassword = "admin123",
    [string]$TeacherMemberId = $env:USN_W47_TEACHER_MEMBER_ID,
    [string]$TeacherPassword = $env:USN_W47_TEACHER_PASSWORD,
    [string]$StockKeeperMemberId = $env:USN_W47_STOCK_KEEPER_MEMBER_ID,
    [string]$StockKeeperPassword = $env:USN_W47_STOCK_KEEPER_PASSWORD,
    [string]$MemberMemberId = "20260001",
    [string]$MemberPassword = "20260001",
    [string]$SecondMemberMemberId = $env:USN_W47_SECOND_MEMBER_MEMBER_ID,
    [string]$SecondMemberPassword = $env:USN_W47_SECOND_MEMBER_PASSWORD,
    [string]$UnrelatedMemberId = $env:USN_W47_UNRELATED_MEMBER_ID,
    [string]$UnrelatedMemberPassword = $env:USN_W47_UNRELATED_MEMBER_PASSWORD,
    [Parameter(Mandatory = $true)]
    [long]$CategoryId,
    [Parameter(Mandatory = $true)]
    [long]$ProjectId,
    [long]$ConversionComponentId = 0,
    [long]$ConversionBatchId = 0,
    [long]$OverdueLoanId = 0,
    [switch]$EnableTestFaultInjection
)

$ErrorActionPreference = "Stop"
$BaseUrl = $BaseUrl.TrimEnd("/")
$runSuffix = [DateTimeOffset]::Now.ToString("yyyyMMddHHmmssfff")
$tempPng = Join-Path ([System.IO.Path]::GetTempPath()) "usn-w47-$runSuffix.png"
$permissionBoundaryComplete = $true
$faultInjectionExecuted = $false
$conversionExecuted = $false

function New-IdempotencyKey {
    return [guid]::NewGuid().ToString()
}

function Assert-Equal {
    param($Actual, $Expected, [string]$Label)
    if ($Actual -ne $Expected) {
        throw "$Label expected '$Expected' but got '$Actual'"
    }
}

function Assert-True {
    param([bool]$Condition, [string]$Label)
    if (-not $Condition) {
        throw "Assertion failed: $Label"
    }
}

function Assert-In {
    param($Actual, [string[]]$Expected, [string]$Label)
    if ($Expected -notcontains $Actual) {
        throw "$Label expected one of [$($Expected -join ', ')] but got '$Actual'"
    }
}

function Get-ApiData {
    param($Response, [string]$Label = "API response")
    Assert-Equal $Response.code 200 "$Label envelope code"
    return $Response.data
}

function Get-OptionalField {
    param($Object, [string]$Name)
    if ($null -eq $Object) { return $null }
    $property = $Object.PSObject.Properties[$Name]
    if ($null -eq $property) { return $null }
    return $property.Value
}

function Invoke-JsonApi {
    param(
        [ValidateSet("GET", "POST", "PUT", "DELETE")]
        [string]$Method,
        [string]$Path,
        [string]$Token = "",
        $Body = $null,
        [string]$IdempotencyKey = "",
        [hashtable]$ExtraHeaders = @{}
    )

    $headers = @{}
    if ($Token) {
        $headers.Authorization = "Bearer $Token"
    }
    if ($IdempotencyKey) {
        $headers["Idempotency-Key"] = $IdempotencyKey
    }
    foreach ($entry in $ExtraHeaders.GetEnumerator()) {
        $headers[$entry.Key] = $entry.Value
    }

    $request = @{
        Uri = "$BaseUrl$Path"
        Method = $Method
        Headers = $headers
        ErrorAction = "Stop"
    }
    if ($null -ne $Body) {
        $request.ContentType = "application/json"
        $request.Body = $Body | ConvertTo-Json -Depth 30 -Compress
    }
    return Invoke-RestMethod @request
}

function Assert-ApiError {
    param(
        [scriptblock]$Action,
        [int]$Status,
        [string[]]$Reason,
        [string]$Label,
        [switch]$RequireTraceId
    )

    try {
        & $Action | Out-Null
    }
    catch {
        $actualStatus = [int]$_.Exception.Response.StatusCode
        $payload = $null
        if ($_.ErrorDetails.Message) {
            $payload = $_.ErrorDetails.Message | ConvertFrom-Json
        }
        Assert-Equal $actualStatus $Status "$Label HTTP status"
        if ($Reason.Count -gt 0) {
            Assert-In $payload.reason $Reason "$Label reason"
        }
        if ($RequireTraceId) {
            Assert-True ([bool]$payload.data.traceId) "$Label data.traceId"
        }
        return $payload
    }
    throw "$Label expected HTTP $Status/$($Reason -join '|') but request succeeded"
}

function Assert-NoInfrastructureFields {
    param($Value, [string]$Label)
    $json = $Value | ConvertTo-Json -Depth 30 -Compress
    $forbidden = @("absolutePath", "localPath", "objectKey", "bucket", "endpoint", "provider", "signedUrl", "temporaryUrl")
    foreach ($field in $forbidden) {
        Assert-True (-not $json.Contains(('"' + $field + '"'))) "$Label does not expose $field"
    }
}

function Login {
    param([string]$MemberId, [string]$Password)
    $response = Invoke-JsonApi -Method POST -Path "/usnhub/user/login" -Body @{
        memberId = $MemberId
        password = $Password
    }
    $data = Get-ApiData $response "login $MemberId"
    Assert-True ([bool]$data.token) "login $MemberId token exists"
    return $data
}

function New-AssetBody {
    param(
        [string]$Name,
        [long]$TargetCategoryId = $CategoryId,
        [long]$TargetProjectId = 0,
        [string]$Location = "A201-W47验收柜",
        [string]$Source = "PURCHASE",
        [string]$SourceNote = $null,
        [decimal]$Price = 1234.56
    )
    return @{
        name = $Name
        categoryId = $TargetCategoryId
        model = "W47-ACCEPT"
        serialNo = "W47-SN-$runSuffix-$([guid]::NewGuid().ToString('N').Substring(0, 6))"
        location = $Location
        responsibleUserId = [long]$admin.user.id
        purchaseSource = $Source
        purchaseSourceNote = $SourceNote
        purchaseRequestId = $null
        purchaseDate = "2026-01-15"
        purchasePrice = $(if ($Source -eq "PURCHASE") { $Price } else { $null })
        projectId = $(if ($TargetProjectId -gt 0) { $TargetProjectId } else { $null })
        notes = "W47 acceptance $runSuffix"
    }
}

function New-LoanBody {
    param([long]$AssetId, [long]$TargetProjectId = 0, [string]$Purpose = "W47 acceptance borrow")
    return @{
        assetId = $AssetId
        purpose = $Purpose
        dueAt = [DateTimeOffset]::Now.AddDays(7).ToString("o")
        projectId = $(if ($TargetProjectId -gt 0) { $TargetProjectId } else { $null })
    }
}

function New-Asset {
    param([string]$Name, [long]$TargetProjectId = 0, [string]$Location = "A201-W47验收柜")
    return Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/assets" -Token $admin.token `
        -IdempotencyKey (New-IdempotencyKey) -Body (New-AssetBody -Name $Name -TargetProjectId $TargetProjectId -Location $Location)) "create asset $Name"
}

function Get-Asset {
    param([long]$AssetId, [string]$Token, [string]$Label = "asset")
    return Get-ApiData (Invoke-JsonApi -Method GET -Path "/api/assets/$AssetId" -Token $Token) "$Label detail"
}

function Get-Loan {
    param([long]$LoanId, [string]$Token, [string]$Label = "loan")
    return Get-ApiData (Invoke-JsonApi -Method GET -Path "/api/asset-loans/$LoanId" -Token $Token) "$Label detail"
}

function Get-Maintenance {
    param([long]$MaintenanceId, [string]$Token, [string]$Label = "maintenance")
    return Get-ApiData (Invoke-JsonApi -Method GET -Path "/api/asset-maintenances/$MaintenanceId" -Token $Token) "$Label detail"
}

function Assert-CostHidden {
    param($Asset, [string]$Label)
    foreach ($field in @("purchaseSource", "purchaseSourceNote", "purchaseRequestId", "purchaseDate", "purchasePrice")) {
        Assert-Equal (Get-OptionalField $Asset $field) $null "$Label hides $field"
    }
}

function Invoke-ParallelPost {
    param([array]$Requests)

    $client = [System.Net.Http.HttpClient]::new()
    $tasks = [System.Collections.Generic.List[System.Threading.Tasks.Task]]::new()
    try {
        foreach ($item in $Requests) {
            $message = [System.Net.Http.HttpRequestMessage]::new([System.Net.Http.HttpMethod]::Post, $item.Uri)
            $message.Headers.Authorization = [System.Net.Http.Headers.AuthenticationHeaderValue]::new("Bearer", $item.Token)
            [void]$message.Headers.TryAddWithoutValidation("Idempotency-Key", $item.Key)
            $json = $item.Body | ConvertTo-Json -Depth 30 -Compress
            $message.Content = [System.Net.Http.StringContent]::new($json, [System.Text.Encoding]::UTF8, "application/json")
            $tasks.Add($client.SendAsync($message))
        }
        [System.Threading.Tasks.Task]::WaitAll([System.Threading.Tasks.Task[]]$tasks.ToArray())

        $results = @()
        foreach ($task in $tasks) {
            $response = $task.Result
            $text = $response.Content.ReadAsStringAsync().Result
            $results += [pscustomobject]@{
                Status = [int]$response.StatusCode
                Payload = ($text | ConvertFrom-Json)
            }
        }
        return $results
    }
    finally {
        $client.Dispose()
    }
}

try {
    [System.IO.File]::WriteAllBytes(
        $tempPng,
        [Convert]::FromBase64String("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=")
    )

    # ---------- 1. 五账号登录 ----------
    $admin = Login -MemberId $AdminMemberId -Password $AdminPassword
    $member = Login -MemberId $MemberMemberId -Password $MemberPassword
    if ($TeacherMemberId -and $TeacherPassword) {
        $teacher = Login -MemberId $TeacherMemberId -Password $TeacherPassword
        $teacherIsReal = $true
    }
    else {
        $teacher = $null
        $teacherIsReal = $false
        $permissionBoundaryComplete = $false
        Write-Warning "No TEACHER credentials supplied; cost visibility uses admin and handover denial is skipped. Full role gate requires USN_W47_TEACHER_*."
    }
    if ($StockKeeperMemberId -and $StockKeeperPassword) {
        $stockKeeper = Login -MemberId $StockKeeperMemberId -Password $StockKeeperPassword
    }
    else {
        $stockKeeper = $admin
        $permissionBoundaryComplete = $false
        Write-Warning "No STOCK_KEEPER credentials supplied; using admin. Full role gate requires USN_W47_STOCK_KEEPER_*."
    }
    if ($SecondMemberMemberId -and $SecondMemberPassword) {
        $secondMember = Login -MemberId $SecondMemberMemberId -Password $SecondMemberPassword
    }
    else {
        $secondMember = $teacher
        $permissionBoundaryComplete = $false
        if ($null -eq $secondMember) {
            throw "A second borrower is required for the concurrent-loan gate. Supply USN_W47_SECOND_MEMBER_* or TEACHER credentials."
        }
        Write-Warning "No second MEMBER credentials supplied; TEACHER is used as the second borrower."
    }
    if ($UnrelatedMemberId -and $UnrelatedMemberPassword) {
        $unrelatedMember = Login -MemberId $UnrelatedMemberId -Password $UnrelatedMemberPassword
    }
    else {
        $unrelatedMember = $null
        $permissionBoundaryComplete = $false
        Write-Warning "No unrelated MEMBER credentials supplied; 404 invisibility is skipped. Full role gate requires USN_W47_UNRELATED_MEMBER_*."
    }

    $roleIds = @($MemberMemberId, $SecondMemberMemberId, $StockKeeperMemberId, $UnrelatedMemberId) |
        Where-Object { $_ } | Select-Object -Unique
    if ($roleIds.Count -lt 4) {
        $permissionBoundaryComplete = $false
    }

    # ---------- 2. 资产创建、成本脱敏与项目可见性 ----------
    $publicAsset = New-Asset -Name "W47验收-公共示波器 $runSuffix"
    $publicAssetId = [long]$publicAsset.id
    Assert-Equal $publicAsset.status "IN_STOCK" "public asset initial status"
    Assert-True ([string]$publicAsset.assetNo).StartsWith("AST-") "public asset number prefix"
    Assert-Equal $publicAsset.availability "AVAILABLE" "public asset availability"

    $projectAsset = New-Asset -Name "W47验收-项目资产 $runSuffix" -TargetProjectId $ProjectId -Location "B301-W47项目柜"
    $projectAssetId = [long]$projectAsset.id
    Assert-Equal $projectAsset.projectId $ProjectId "project asset projectId"

    $memberView = Get-Asset -AssetId $publicAssetId -Token $member.token -Label "member public asset"
    Assert-CostHidden $memberView "member public asset"
    Assert-Equal $memberView.projectName $null "member public asset projectName"

    $costViewer = $(if ($teacherIsReal) { $teacher } else { $admin })
    $teacherView = Get-Asset -AssetId $publicAssetId -Token $costViewer.token -Label "cost-visible public asset"
    Assert-Equal ([decimal](Get-OptionalField $teacherView "purchasePrice")) ([decimal]1234.56) "teacher sees purchase price"
    Assert-Equal (Get-OptionalField $teacherView "purchaseSource") "PURCHASE" "teacher sees purchase source"

    if ($null -ne $unrelatedMember) {
        Assert-ApiError -Status 404 -Reason @("ASSET_NOT_FOUND") -Label "unrelated member reads project asset" -RequireTraceId -Action {
            Invoke-JsonApi -Method GET -Path "/api/assets/$projectAssetId" -Token $unrelatedMember.token
        } | Out-Null
        $unrelatedList = Get-ApiData (Invoke-JsonApi -Method GET -Path "/api/assets?page=1&pageSize=50&keyword=W47验收-项目资产" -Token $unrelatedMember.token) "unrelated asset list"
        Assert-Equal ([long]$unrelatedList.total) 0 "unrelated member list hides project asset"
    }

    # ---------- 3. 借用申请、幂等与五角色权限 ----------
    $loanKey = New-IdempotencyKey
    $loanBody = New-LoanBody -AssetId $publicAssetId
    $loan = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-loans" -Token $member.token `
        -IdempotencyKey $loanKey -Body $loanBody) "create loan"
    $loanId = [long]$loan.id
    Assert-Equal $loan.status "REQUESTED" "new loan status"

    $assetAfterRequest = Get-Asset -AssetId $publicAssetId -Token $stockKeeper.token -Label "asset after request"
    Assert-Equal $assetAfterRequest.status "IN_STOCK" "request does not change asset status"
    Assert-Equal $assetAfterRequest.availability "HELD_FOR_HANDOVER" "request derives HELD_FOR_HANDOVER"

    $loanReplay = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-loans" -Token $member.token `
        -IdempotencyKey $loanKey -Body $loanBody) "loan replay"
    Assert-Equal $loanReplay.id $loanId "loan replay id"
    $changedLoanBody = $loanBody.Clone()
    $changedLoanBody.purpose = "different purpose on the same key"
    Assert-ApiError -Status 409 -Reason @("IDEMPOTENCY_KEY_REUSED") -Label "loan key reused with changed body" -RequireTraceId -Action {
        Invoke-JsonApi -Method POST -Path "/api/asset-loans" -Token $member.token -IdempotencyKey $loanKey -Body $changedLoanBody
    } | Out-Null

    Assert-ApiError -Status 409 -Reason @("ASSET_LOAN_ACTIVE_EXISTS", "ASSET_CONCURRENT_CONFLICT") -Label "second active loan on same asset" -RequireTraceId -Action {
        Invoke-JsonApi -Method POST -Path "/api/asset-loans" -Token $secondMember.token `
            -IdempotencyKey (New-IdempotencyKey) -Body (New-LoanBody -AssetId $publicAssetId -Purpose "duplicate active loan")
    } | Out-Null

    if ($teacherIsReal) {
        Assert-ApiError -Status 403 -Reason @("ASSET_HANDOVER_DENIED", "ASSET_OPERATION_DENIED") -Label "teacher cannot confirm handover" -RequireTraceId -Action {
            Invoke-JsonApi -Method POST -Path "/api/asset-loans/$loanId/confirm-handover" -Token $teacher.token `
                -IdempotencyKey (New-IdempotencyKey) -Body @{
                    loanVersion = [int]$loan.version
                    assetVersion = [int]$assetAfterRequest.version
                    condition = "W47 teacher must be denied"
                    mediaIds = @()
                }
        } | Out-Null
    }

    # ---------- 4. 确认交接：原子状态变化、同 key 重放、过期版本 ----------
    $handoverBody = @{
        loanVersion = [int]$loan.version
        assetVersion = [int]$assetAfterRequest.version
        condition = "主机与电源线完好"
        mediaIds = @()
    }
    $handoverKey = New-IdempotencyKey
    $handedOver = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-loans/$loanId/confirm-handover" `
        -Token $stockKeeper.token -IdempotencyKey $handoverKey -Body $handoverBody) "confirm handover"
    Assert-Equal $handedOver.status "BORROWED" "loan status after handover"
    $assetAfterHandover = Get-Asset -AssetId $publicAssetId -Token $stockKeeper.token -Label "asset after handover"
    Assert-Equal $assetAfterHandover.status "BORROWED" "asset status after handover"

    $handoverReplay = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-loans/$loanId/confirm-handover" `
        -Token $stockKeeper.token -IdempotencyKey $handoverKey -Body $handoverBody) "handover replay"
    Assert-Equal $handoverReplay.status "BORROWED" "handover replay status"
    Assert-Equal $handoverReplay.version $handedOver.version "handover replay does not bump version"
    $changedHandoverBody = $handoverBody.Clone()
    $changedHandoverBody.condition = "changed condition on same key"
    Assert-ApiError -Status 409 -Reason @("IDEMPOTENCY_KEY_REUSED") -Label "handover key reused with changed body" -RequireTraceId -Action {
        Invoke-JsonApi -Method POST -Path "/api/asset-loans/$loanId/confirm-handover" `
            -Token $stockKeeper.token -IdempotencyKey $handoverKey -Body $changedHandoverBody
    } | Out-Null

    Assert-ApiError -Status 409 -Reason @("VERSION_CONFLICT") -Label "stale asset edit after handover" -RequireTraceId -Action {
        Invoke-JsonApi -Method PUT -Path "/api/assets/$publicAssetId" -Token $admin.token `
            -IdempotencyKey (New-IdempotencyKey) -Body @{
                name = "W47 stale edit $runSuffix"
                categoryId = $CategoryId
                location = "A201-W47验收柜"
                responsibleUserId = [long]$admin.user.id
                purchaseSource = "PURCHASE"
                purchaseDate = "2026-01-15"
                purchasePrice = 1234.56
                assetVersion = [int]$assetAfterRequest.version
            }
    } | Out-Null

    # ---------- 5. 借出中禁止维护/退役 ----------
    Assert-ApiError -Status 409 -Reason @("ASSET_STATE_CONFLICT", "ASSET_MAINTENANCE_ACTIVE_EXISTS") -Label "maintenance on borrowed asset" -RequireTraceId -Action {
        Invoke-JsonApi -Method POST -Path "/api/asset-maintenances" -Token $stockKeeper.token `
            -IdempotencyKey (New-IdempotencyKey) -Body @{
                assetId = $publicAssetId
                type = "REPAIR"
                problemDescription = "BORROWED must reject direct maintenance"
                mediaIds = @()
                assetVersion = [int]$assetAfterHandover.version
            }
    } | Out-Null
    Assert-ApiError -Status 409 -Reason @("ASSET_STATE_CONFLICT", "ASSET_RETIRE_DENIED") -Label "retire borrowed asset" -RequireTraceId -Action {
        Invoke-JsonApi -Method POST -Path "/api/assets/$publicAssetId/retire" -Token $admin.token `
            -IdempotencyKey (New-IdempotencyKey) -Body @{
                assetVersion = [int]$assetAfterHandover.version
                reason = "BORROWED must reject retire"
            }
    } | Out-Null
    Assert-ApiError -Status 403 -Reason @("ASSET_OPERATION_DENIED", "ASSET_RETIRE_DENIED") -Label "stock keeper cannot retire" -RequireTraceId -Action {
        Invoke-JsonApi -Method POST -Path "/api/assets/$publicAssetId/retire" -Token $stockKeeper.token `
            -IdempotencyKey (New-IdempotencyKey) -Body @{
                assetVersion = [int]$assetAfterHandover.version
                reason = "STOCK_KEEPER must be denied"
            }
    } | Out-Null

    # ---------- 6. 正常归还 ----------
    $returnRequest = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-loans/$loanId/request-return" `
        -Token $member.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            loanVersion = [int]$handedOver.version
            condition = "NORMAL"
            note = $null
            mediaIds = @()
        }) "request normal return"
    Assert-Equal $returnRequest.status "RETURN_REQUESTED" "loan status after return request"
    $assetDuringReturn = Get-Asset -AssetId $publicAssetId -Token $stockKeeper.token -Label "asset during return request"
    Assert-Equal $assetDuringReturn.status "BORROWED" "return request keeps asset BORROWED"

    $normalAccepted = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-loans/$loanId/confirm-return" `
        -Token $stockKeeper.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            loanVersion = [int]$returnRequest.version
            assetVersion = [int]$assetDuringReturn.version
            acceptedCondition = "NORMAL"
            acceptedNote = "W47 normal acceptance"
            mediaIds = @()
        }) "confirm normal return"
    Assert-Equal $normalAccepted.status "RETURNED" "loan status after normal return"
    $assetAfterReturn = Get-Asset -AssetId $publicAssetId -Token $stockKeeper.token -Label "asset after normal return"
    Assert-Equal $assetAfterReturn.status "IN_STOCK" "asset back to IN_STOCK after normal return"

    # ---------- 7. 损坏归还：故障注入 + 原子转维护 + 维护完成 ----------
    $damagedAsset = New-Asset -Name "W47验收-损坏归还资产 $runSuffix" -Location "A201-W47损坏柜"
    $damagedAssetId = [long]$damagedAsset.id
    $damagedLoan = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-loans" -Token $member.token `
        -IdempotencyKey (New-IdempotencyKey) -Body (New-LoanBody -AssetId $damagedAssetId -Purpose "damaged return acceptance")) "create damaged loan"
    $damagedLoanId = [long]$damagedLoan.id
    $damagedAssetBeforeHandover = Get-Asset -AssetId $damagedAssetId -Token $stockKeeper.token -Label "damaged asset before handover"
    $damagedHandedOver = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-loans/$damagedLoanId/confirm-handover" `
        -Token $stockKeeper.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            loanVersion = [int]$damagedLoan.version
            assetVersion = [int]$damagedAssetBeforeHandover.version
            condition = "交付时完好"
            mediaIds = @()
        }) "handover damaged-path asset"
    $damagedAssetBorrowed = Get-Asset -AssetId $damagedAssetId -Token $stockKeeper.token -Label "damaged asset borrowed"
    Assert-Equal $damagedAssetBorrowed.status "BORROWED" "damaged-path asset BORROWED"

    $damagedReturnRequest = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-loans/$damagedLoanId/request-return" `
        -Token $member.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            loanVersion = [int]$damagedHandedOver.version
            condition = "DAMAGED"
            note = "CH1 接口松动，外壳有裂纹"
            mediaIds = @()
        }) "request damaged return"
    Assert-Equal $damagedReturnRequest.status "RETURN_REQUESTED" "damaged return request status"

    if ($EnableTestFaultInjection) {
        $faultInjectionExecuted = $true
        Assert-ApiError -Status 500 -Reason @("ASSET_LOAN_TRANSACTION_FAILED", "ASSET_TRANSACTION_FAILED") -Label "damaged return fault injection" -RequireTraceId -Action {
            Invoke-JsonApi -Method POST -Path "/api/asset-loans/$damagedLoanId/confirm-return" `
                -Token $stockKeeper.token -IdempotencyKey (New-IdempotencyKey) `
                -ExtraHeaders @{ "X-USN-Test-Fault" = "ASSET_RETURN_AFTER_LOAN_UPDATE" } -Body @{
                    loanVersion = [int]$damagedReturnRequest.version
                    assetVersion = [int]$damagedAssetBorrowed.version
                    acceptedCondition = "DAMAGED"
                    acceptedNote = "fault injection must roll back"
                    mediaIds = @()
                }
        } | Out-Null
        $loanAfterFault = Get-Loan -LoanId $damagedLoanId -Token $stockKeeper.token -Label "damaged loan after fault"
        $assetAfterFault = Get-Asset -AssetId $damagedAssetId -Token $stockKeeper.token -Label "damaged asset after fault"
        Assert-Equal $loanAfterFault.status "RETURN_REQUESTED" "return fault leaves loan RETURN_REQUESTED"
        Assert-Equal $assetAfterFault.status "BORROWED" "return fault leaves asset BORROWED"
        $maintenanceListAfterFault = Get-ApiData (Invoke-JsonApi -Method GET -Path "/api/asset-maintenances?page=1&pageSize=50&assetId=$damagedAssetId" -Token $stockKeeper.token) "maintenance list after return fault"
        Assert-Equal ([long]$maintenanceListAfterFault.total) 0 "return fault leaves no maintenance"
    }
    else {
        Write-Warning "Transaction-failure scenarios NOT fully run. Re-run with -EnableTestFaultInjection on the test profile for the W47 gate."
    }

    $damagedAccepted = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-loans/$damagedLoanId/confirm-return" `
        -Token $stockKeeper.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            loanVersion = [int]$damagedReturnRequest.version
            assetVersion = [int]$damagedAssetBorrowed.version
            acceptedCondition = "DAMAGED"
            acceptedNote = "验收损坏，转维护"
            mediaIds = @()
        }) "confirm damaged return"
    Assert-Equal $damagedAccepted.status "RETURNED" "damaged loan status"
    $damagedAssetInMaintenance = Get-Asset -AssetId $damagedAssetId -Token $stockKeeper.token -Label "damaged asset maintenance"
    Assert-Equal $damagedAssetInMaintenance.status "MAINTENANCE" "damaged return moves asset to MAINTENANCE"
    Assert-True ($damagedAssetInMaintenance.status -ne "BORROWED") "asset is not simultaneously BORROWED"

    $maintenanceList = Get-ApiData (Invoke-JsonApi -Method GET -Path "/api/asset-maintenances?page=1&pageSize=50&assetId=$damagedAssetId" -Token $stockKeeper.token) "maintenance list after damaged return"
    Assert-Equal ([long]$maintenanceList.total) 1 "damaged return creates exactly one maintenance"
    $maintenance = $maintenanceList.items[0]
    $maintenanceId = [long]$maintenance.id
    Assert-Equal ([long]$maintenance.sourceLoanId) $damagedLoanId "maintenance links source loan"
    Assert-Equal $maintenance.status "CREATED" "damaged maintenance initial status"

    $started = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-maintenances/$maintenanceId/start" `
        -Token $stockKeeper.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            version = [int]$maintenance.version
            assetVersion = [int]$damagedAssetInMaintenance.version
            assignedToUserId = [long]$stockKeeper.user.id
            note = "开始检修"
        }) "start damaged maintenance"
    Assert-Equal $started.status "IN_PROGRESS" "maintenance started"

    if ($EnableTestFaultInjection) {
        Assert-ApiError -Status 500 -Reason @("ASSET_MAINTENANCE_TRANSACTION_FAILED", "ASSET_TRANSACTION_FAILED") -Label "maintenance complete fault injection" -RequireTraceId -Action {
            Invoke-JsonApi -Method POST -Path "/api/asset-maintenances/$maintenanceId/complete" `
                -Token $stockKeeper.token -IdempotencyKey (New-IdempotencyKey) `
                -ExtraHeaders @{ "X-USN-Test-Fault" = "ASSET_MAINTENANCE_COMPLETE_AFTER_ASSET_UPDATE" } -Body @{
                    version = [int]$started.version
                    assetVersion = [int]$damagedAssetInMaintenance.version
                    cost = 0
                    result = "REPAIRED"
                    disposition = "IN_STOCK"
                    resultNote = "fault injection must roll back"
                    mediaIds = @()
                }
        } | Out-Null
        $maintenanceAfterFault = Get-Maintenance -MaintenanceId $maintenanceId -Token $stockKeeper.token -Label "maintenance after fault"
        $assetAfterMaintenanceFault = Get-Asset -AssetId $damagedAssetId -Token $stockKeeper.token -Label "asset after maintenance fault"
        Assert-Equal $maintenanceAfterFault.status "IN_PROGRESS" "maintenance fault leaves IN_PROGRESS"
        Assert-Equal $assetAfterMaintenanceFault.status "MAINTENANCE" "maintenance fault leaves asset MAINTENANCE"
    }

    $completed = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-maintenances/$maintenanceId/complete" `
        -Token $stockKeeper.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            version = [int]$started.version
            assetVersion = [int]$damagedAssetInMaintenance.version
            cost = 0
            result = "REPAIRED"
            disposition = "IN_STOCK"
            resultNote = "更换接口并完成验收"
            mediaIds = @()
        }) "complete damaged maintenance"
    Assert-Equal $completed.status "COMPLETED" "maintenance completed"
    $damagedAssetRestored = Get-Asset -AssetId $damagedAssetId -Token $stockKeeper.token -Label "damaged asset restored"
    Assert-Equal $damagedAssetRestored.status "IN_STOCK" "maintenance completion returns asset to IN_STOCK"

    # ---------- 8. 不可修复完成到 RETIRED ----------
    $retiredAsset = New-Asset -Name "W47验收-退役资产 $runSuffix" -Location "A201-W47退役柜"
    $retiredAssetId = [long]$retiredAsset.id
    $repairMaintenance = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-maintenances" `
        -Token $admin.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            assetId = $retiredAssetId
            type = "REPAIR"
            problemDescription = "主板烧毁，评估是否可修复"
            mediaIds = @()
            assetVersion = [int]$retiredAsset.version
        }) "create repair maintenance"
    $retiredAssetInMaintenance = Get-Asset -AssetId $retiredAssetId -Token $admin.token -Label "retired-path asset maintenance"
    Assert-Equal $retiredAssetInMaintenance.status "MAINTENANCE" "direct maintenance moves asset to MAINTENANCE"
    $repairStart = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-maintenances/$($repairMaintenance.id)/start" `
        -Token $admin.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            version = [int]$repairMaintenance.version
            assetVersion = [int]$retiredAssetInMaintenance.version
            assignedToUserId = [long]$admin.user.id
            note = "拆机检测"
        }) "start repair maintenance"
    Assert-ApiError -Status 403 -Reason @("ASSET_MAINTENANCE_DENIED", "ASSET_OPERATION_DENIED") -Label "stock keeper cannot complete to RETIRED" -RequireTraceId -Action {
        Invoke-JsonApi -Method POST -Path "/api/asset-maintenances/$($repairMaintenance.id)/complete" `
            -Token $stockKeeper.token -IdempotencyKey (New-IdempotencyKey) -Body @{
                version = [int]$repairStart.version
                assetVersion = [int]$retiredAssetInMaintenance.version
                cost = 0
                result = "UNREPAIRABLE"
                disposition = "RETIRED"
                resultNote = "STOCK_KEEPER must not retire"
                mediaIds = @()
            }
    } | Out-Null
    $repairCompleted = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-maintenances/$($repairMaintenance.id)/complete" `
        -Token $admin.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            version = [int]$repairStart.version
            assetVersion = [int]$retiredAssetInMaintenance.version
            cost = 0
            result = "UNREPAIRABLE"
            disposition = "RETIRED"
            resultNote = "主板不可修复，管理员确认退役"
            mediaIds = @()
        }) "complete unrepairable maintenance"
    Assert-Equal $repairCompleted.status "COMPLETED" "unrepairable maintenance completed"
    Assert-Equal $repairCompleted.completionDisposition "RETIRED" "unrepairable disposition RETIRED"
    $retiredAssetAfter = Get-Asset -AssetId $retiredAssetId -Token $admin.token -Label "retired asset"
    Assert-Equal $retiredAssetAfter.status "RETIRED" "asset RETIRED after unrepairable"
    Assert-ApiError -Status 409 -Reason @("ASSET_STATE_CONFLICT", "ASSET_LOAN_INVALID_TRANSITION") -Label "cannot borrow RETIRED asset" -RequireTraceId -Action {
        Invoke-JsonApi -Method POST -Path "/api/asset-loans" -Token $member.token `
            -IdempotencyKey (New-IdempotencyKey) -Body (New-LoanBody -AssetId $retiredAssetId -Purpose "must be rejected")
    } | Out-Null

    # ---------- 9. 遗失与恢复 ----------
    $lostAsset = New-Asset -Name "W47验收-遗失资产 $runSuffix" -Location "A201-W47遗失柜"
    $lostAssetId = [long]$lostAsset.id
    $lost = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/assets/$lostAssetId/mark-lost" `
        -Token $admin.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            assetVersion = [int]$lostAsset.version
            reason = "清点未见实物，登记遗失"
        }) "mark asset lost"
    Assert-Equal $lost.status "LOST" "asset marked LOST"
    Assert-ApiError -Status 409 -Reason @("ASSET_STATE_CONFLICT", "ASSET_LOAN_INVALID_TRANSITION") -Label "cannot borrow LOST asset" -RequireTraceId -Action {
        Invoke-JsonApi -Method POST -Path "/api/asset-loans" -Token $member.token `
            -IdempotencyKey (New-IdempotencyKey) -Body (New-LoanBody -AssetId $lostAssetId -Purpose "lost must reject")
    } | Out-Null
    $recovered = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/assets/$lostAssetId/recover" `
        -Token $admin.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            assetVersion = [int]$lost.version
            disposition = "IN_STOCK"
            reason = "在备用柜找到实物"
            location = "A201-W47验收柜"
            inspectionNote = "外观与功能检查正常"
        }) "recover asset"
    Assert-Equal $recovered.status "IN_STOCK" "asset recovered to IN_STOCK"
    $recoveredLoan = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-loans" -Token $member.token `
        -IdempotencyKey (New-IdempotencyKey) -Body (New-LoanBody -AssetId $lostAssetId -Purpose "borrow after recover")) "borrow recovered asset"
    Assert-Equal $recoveredLoan.status "REQUESTED" "recovered asset can be requested"
    $canceled = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-loans/$($recoveredLoan.id)/cancel" `
        -Token $member.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            loanVersion = [int]$recoveredLoan.version
            reason = "验收后取消"
        }) "cancel recovered loan"
    Assert-Equal $canceled.status "CANCELED" "borrower can cancel REQUESTED"

    # ---------- 10. 并发申请同一资产 ----------
    $concurrentAsset = New-Asset -Name "W47验收-并发资产 $runSuffix" -Location "A201-W47并发柜"
    $concurrentAssetId = [long]$concurrentAsset.id
    $concurrentResults = Invoke-ParallelPost -Requests @(
        @{
            Uri = "$BaseUrl/api/asset-loans"
            Token = $member.token
            Key = New-IdempotencyKey
            Body = New-LoanBody -AssetId $concurrentAssetId -Purpose "concurrent member A"
        },
        @{
            Uri = "$BaseUrl/api/asset-loans"
            Token = $secondMember.token
            Key = New-IdempotencyKey
            Body = New-LoanBody -AssetId $concurrentAssetId -Purpose "concurrent member B"
        }
    )
    $concurrentSuccess = @($concurrentResults | Where-Object { $_.Status -eq 200 })
    $concurrentConflict = @($concurrentResults | Where-Object { $_.Status -eq 409 })
    Assert-Equal $concurrentSuccess.Count 1 "exactly one concurrent loan succeeds"
    Assert-Equal $concurrentConflict.Count 1 "exactly one concurrent loan conflicts"
    Assert-In $concurrentConflict[0].Payload.reason @("ASSET_LOAN_ACTIVE_EXISTS", "ASSET_CONCURRENT_CONFLICT") "concurrent conflict reason"

    $concurrentLoans = Get-ApiData (Invoke-JsonApi -Method GET -Path "/api/asset-loans?page=1&pageSize=50&assetId=$concurrentAssetId" -Token $stockKeeper.token) "concurrent loan list"
    $activeConcurrent = @($concurrentLoans.items | Where-Object { @("REQUESTED", "BORROWED", "RETURN_REQUESTED") -contains $_.status })
    Assert-Equal $activeConcurrent.Count 1 "only one active loan remains"
    $winner = $concurrentSuccess[0].Payload.data
    $winnerCancel = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-loans/$($winner.id)/cancel" `
        -Token $admin.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            loanVersion = [int]$winner.version
            reason = "并发验收收尾"
        }) "cancel concurrent winner"
    Assert-Equal $winnerCancel.status "CANCELED" "concurrent winner canceled"

    # ---------- 11. 交接事务故障注入 ----------
    $handoverFaultAsset = New-Asset -Name "W47验收-交接故障资产 $runSuffix" -Location "A201-W47故障柜"
    $handoverFaultAssetId = [long]$handoverFaultAsset.id
    $handoverFaultLoan = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-loans" -Token $member.token `
        -IdempotencyKey (New-IdempotencyKey) -Body (New-LoanBody -AssetId $handoverFaultAssetId -Purpose "handover fault acceptance")) "create handover-fault loan"
    $handoverFaultAssetBefore = Get-Asset -AssetId $handoverFaultAssetId -Token $stockKeeper.token -Label "handover-fault asset before"
    if ($EnableTestFaultInjection) {
        Assert-ApiError -Status 500 -Reason @("ASSET_LOAN_TRANSACTION_FAILED", "ASSET_TRANSACTION_FAILED") -Label "handover fault injection" -RequireTraceId -Action {
            Invoke-JsonApi -Method POST -Path "/api/asset-loans/$($handoverFaultLoan.id)/confirm-handover" `
                -Token $stockKeeper.token -IdempotencyKey (New-IdempotencyKey) `
                -ExtraHeaders @{ "X-USN-Test-Fault" = "ASSET_HANDOVER_AFTER_ASSET_UPDATE" } -Body @{
                    loanVersion = [int]$handoverFaultLoan.version
                    assetVersion = [int]$handoverFaultAssetBefore.version
                    condition = "fault injection must roll back"
                    mediaIds = @()
                }
        } | Out-Null
        $handoverFaultLoanAfter = Get-Loan -LoanId $handoverFaultLoan.id -Token $stockKeeper.token -Label "handover-fault loan after"
        $handoverFaultAssetAfter = Get-Asset -AssetId $handoverFaultAssetId -Token $stockKeeper.token -Label "handover-fault asset after"
        Assert-Equal $handoverFaultLoanAfter.status "REQUESTED" "handover fault leaves loan REQUESTED"
        Assert-Equal $handoverFaultAssetAfter.status "IN_STOCK" "handover fault leaves asset IN_STOCK"
        Assert-Equal $handoverFaultAssetAfter.availability "HELD_FOR_HANDOVER" "handover fault keeps HELD_FOR_HANDOVER"
    }
    $handoverFaultRetry = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-loans/$($handoverFaultLoan.id)/confirm-handover" `
        -Token $stockKeeper.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            loanVersion = [int]$handoverFaultLoan.version
            assetVersion = [int]$handoverFaultAssetBefore.version
            condition = "故障回滚后重新交接"
            mediaIds = @()
        }) "retry handover after fault"
    Assert-Equal $handoverFaultRetry.status "BORROWED" "handover retry succeeds"

    # ---------- 12. 图片与 ACL ----------
    $imageUploadRaw = & curl.exe --silent --show-error --fail-with-body `
        --request POST "$BaseUrl/api/assets/$publicAssetId/images" `
        --header "Authorization: Bearer $($admin.token)" `
        --header "Idempotency-Key: $(New-IdempotencyKey)" `
        --form "file=@$tempPng;type=image/png" `
        --form-string "assetVersion=$([int]$assetAfterReturn.version)" `
        --form-string "sortOrder=0"
    if ($LASTEXITCODE -ne 0) {
        throw "asset image upload failed: $imageUploadRaw"
    }
    $imageUpload = $imageUploadRaw | ConvertFrom-Json
    $imageData = Get-ApiData $imageUpload "asset image upload"
    Assert-NoInfrastructureFields $imageData "asset image response"
    $mediaId = [long](Get-OptionalField $imageData "mediaId")
    if ($mediaId -le 0) {
        $mediaId = [long](Get-OptionalField (Get-OptionalField $imageData "media") "id")
    }
    Assert-True ($mediaId -gt 0) "asset image returns mediaId"

    $images = Get-ApiData (Invoke-JsonApi -Method GET -Path "/api/assets/$publicAssetId/images" -Token $member.token) "member asset images"
    Assert-True ($images.Count -ge 1) "member can read visible asset images"
    Assert-NoInfrastructureFields $images "member asset image list"

    $assetWithImage = Get-Asset -AssetId $publicAssetId -Token $member.token -Label "member asset with image"
    Assert-CostHidden $assetWithImage "member asset with image"
    Assert-True ((Get-OptionalField $assetWithImage "imageState") -ne $null) "asset returns imageState"

    # ---------- 13. D1：库存转资产（可选，提供批次参数时执行） ----------
    if ($ConversionComponentId -gt 0 -and $ConversionBatchId -gt 0) {
        $conversionExecuted = $true
        $balanceBefore = Get-ApiData (Invoke-JsonApi -Method GET -Path "/api/inventory/components/$ConversionComponentId" -Token $stockKeeper.token) "conversion balance before"
        $movementsBefore = Get-ApiData (Invoke-JsonApi -Method GET -Path "/api/inventory/movements?page=1&pageSize=1&componentId=$ConversionComponentId" -Token $stockKeeper.token) "conversion movements before"

        if ($EnableTestFaultInjection) {
            Assert-ApiError -Status 500 -Reason @("ASSET_TRANSACTION_FAILED") -Label "conversion fault injection" -RequireTraceId -Action {
                Invoke-JsonApi -Method POST -Path "/api/assets/from-inventory" -Token $stockKeeper.token `
                    -IdempotencyKey (New-IdempotencyKey) `
                    -ExtraHeaders @{ "X-USN-Test-Fault" = "ASSET_CONVERSION_AFTER_MOVEMENT" } -Body @{
                        batchId = $ConversionBatchId
                        name = "W47验收-转换故障 $runSuffix"
                        categoryId = $CategoryId
                        location = "A201-W47转换柜"
                        responsibleUserId = [long]$stockKeeper.user.id
                        projectId = $null
                    }
            } | Out-Null
            $balanceAfterFault = Get-ApiData (Invoke-JsonApi -Method GET -Path "/api/inventory/components/$ConversionComponentId" -Token $stockKeeper.token) "conversion balance after fault"
            $movementsAfterFault = Get-ApiData (Invoke-JsonApi -Method GET -Path "/api/inventory/movements?page=1&pageSize=1&componentId=$ConversionComponentId" -Token $stockKeeper.token) "conversion movements after fault"
            Assert-Equal $balanceAfterFault.onHandQuantity $balanceBefore.onHandQuantity "conversion fault leaves on-hand unchanged"
            Assert-Equal $movementsAfterFault.total $movementsBefore.total "conversion fault leaves movement count unchanged"
        }

        $converted = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/assets/from-inventory" `
            -Token $stockKeeper.token -IdempotencyKey (New-IdempotencyKey) -Body @{
                batchId = $ConversionBatchId
                name = "W47验收-库存转资产 $runSuffix"
                categoryId = $CategoryId
                location = "A201-W47转换柜"
                responsibleUserId = [long]$stockKeeper.user.id
                projectId = $null
            }) "convert inventory to asset"
        Assert-Equal ([long]$converted.sourceInventoryBatchId) $ConversionBatchId "converted asset source batch"
        Assert-True ([long]$converted.sourceMovementId -gt 0) "converted asset source movement"
        Assert-Equal $converted.status "IN_STOCK" "converted asset IN_STOCK"

        $balanceAfter = Get-ApiData (Invoke-JsonApi -Method GET -Path "/api/inventory/components/$ConversionComponentId" -Token $stockKeeper.token) "conversion balance after"
        $movementsAfter = Get-ApiData (Invoke-JsonApi -Method GET -Path "/api/inventory/movements?page=1&pageSize=20&componentId=$ConversionComponentId" -Token $stockKeeper.token) "conversion movements after"
        Assert-Equal ([decimal]$balanceAfter.onHandQuantity) ([decimal]$balanceBefore.onHandQuantity - 1) "conversion deducts exactly one unit"
        Assert-Equal ([long]$movementsAfter.total) ([long]$movementsBefore.total + 1) "conversion writes exactly one movement"
        $conversionMovements = @($movementsAfter.items | Where-Object {
            $_.id -eq [long]$converted.sourceMovementId
        })
        Assert-Equal $conversionMovements.Count 1 "source movement is uniquely traceable"
        $conversionJson = $conversionMovements[0] | ConvertTo-Json -Depth 20 -Compress
        Assert-True $conversionJson.Contains("ASSET_CONVERSION_OUT") "conversion movement type is ASSET_CONVERSION_OUT"
        Assert-True $conversionJson.Contains([string]$converted.sourceMovementId) "conversion movement id matches source"
    }
    else {
        Write-Warning "D1 conversion scenario NOT RUN. Supply -ConversionComponentId and -ConversionBatchId for the full W47 gate."
    }

    # ---------- 14. 逾期派生（可选，提供既有逾期借用时执行） ----------
    if ($OverdueLoanId -gt 0) {
        $overdueLoan = Get-Loan -LoanId $OverdueLoanId -Token $stockKeeper.token -Label "overdue loan"
        Assert-True ([bool]$overdueLoan.overdue) "existing loan is overdue by database time"
        Assert-True ($null -ne (Get-OptionalField $overdueLoan "overdueDurationMinutes")) "overdue duration is derived"
        $overdueJson = $overdueLoan | ConvertTo-Json -Depth 20 -Compress
        foreach ($feeField in @("penalty", "fine", "feeAmount", "accountsReceivable")) {
            Assert-True (-not $overdueJson.Contains(('"' + $feeField + '"'))) "overdue does not generate $feeField"
        }
    }
    else {
        Write-Warning "Overdue derivation scenario NOT RUN. Supply -OverdueLoanId for the overdue gate."
    }

    # ---------- 15. 匿名访问 ----------
    Assert-ApiError -Status 401 -Reason @("TOKEN_MISSING") -Label "anonymous asset access" -RequireTraceId -Action {
        Invoke-JsonApi -Method GET -Path "/api/assets/$publicAssetId"
    } | Out-Null

    if ($permissionBoundaryComplete -and $faultInjectionExecuted -and $conversionExecuted) {
        Write-Host "W47 REAL INTEGRATION PASSED: publicAsset=$publicAssetId projectAsset=$projectAssetId damagedMaintenance=$maintenanceId media=$mediaId"
    }
    else {
        Write-Warning "W47 SCENARIOS COMPLETED WITH INCOMPLETE GATE: 五账号/故障注入/D1 转换至少一项未完整执行。Do not declare W47 VERIFIED."
    }
}
finally {
    if (Test-Path -LiteralPath $tempPng) {
        Remove-Item -LiteralPath $tempPng -Force
    }
}
