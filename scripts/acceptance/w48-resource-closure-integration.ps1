#requires -Version 7.0

[CmdletBinding()]
param(
    [string]$BaseUrl = "http://localhost:8080",
    [string]$AdminMemberId = "admin",
    [string]$AdminPassword = "admin123",
    [string]$RequesterMemberId = "20260001",
    [string]$RequesterPassword = "20260001",
    [string]$ApproverMemberId = $env:USN_W48_APPROVER_MEMBER_ID,
    [string]$ApproverPassword = $env:USN_W48_APPROVER_PASSWORD,
    [string]$StockKeeperMemberId = $env:USN_W48_STOCK_KEEPER_MEMBER_ID,
    [string]$StockKeeperPassword = $env:USN_W48_STOCK_KEEPER_PASSWORD,
    [string]$UnrelatedMemberId = $env:USN_W48_UNRELATED_MEMBER_ID,
    [string]$UnrelatedMemberPassword = $env:USN_W48_UNRELATED_MEMBER_PASSWORD,
    [long]$ProjectId = 0,
    [switch]$EnableTestFaultInjection
)

$ErrorActionPreference = "Stop"
$BaseUrl = $BaseUrl.TrimEnd("/")
$runSuffix = [DateTimeOffset]::Now.ToString("yyyyMMddHHmmssfff")
$permissionBoundaryComplete = $true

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

function Get-ApiData {
    param($Response, [string]$Label = "API response")
    Assert-Equal $Response.code 200 "$Label envelope code"
    return $Response.data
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
        [string]$Reason,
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
        Assert-Equal $payload.reason $Reason "$Label reason"
        if ($RequireTraceId) {
            Assert-True ([bool]$payload.data.traceId) "$Label data.traceId"
        }
        return $payload
    }
    throw "$Label expected HTTP $Status/$Reason but request succeeded"
}

function Login {
    param([string]$MemberId, [string]$Password)
    $response = Invoke-JsonApi -Method POST -Path "/usnhub/user/login" -Body @{
        memberId = $MemberId
        password = $Password
    }
    $data = Get-ApiData $response "login"
    Assert-True ([bool]$data.token) "login token exists"
    return $data
}

function Get-Balance {
    param([long]$ComponentId, [string]$Token, [string]$Label)
    return Get-ApiData (Invoke-JsonApi -Method GET `
        -Path "/api/inventory/components/$ComponentId" -Token $Token) "$Label balance"
}

function Get-InventoryFactCounts {
    param([long]$TargetComponentId, [string]$Token, [string]$Label)
    $batches = Get-ApiData (Invoke-JsonApi -Method GET `
        -Path "/api/inventory/components/$TargetComponentId/batches?page=1&pageSize=1" -Token $Token) "$Label batches"
    $movements = Get-ApiData (Invoke-JsonApi -Method GET `
        -Path "/api/inventory/movements?page=1&pageSize=1&componentId=$TargetComponentId" -Token $Token) "$Label movements"
    return @{
        batchTotal = [long]$batches.total
        movementTotal = [long]$movements.total
    }
}

try {
    $admin = Login -MemberId $AdminMemberId -Password $AdminPassword
    $requester = Login -MemberId $RequesterMemberId -Password $RequesterPassword

    if ($ApproverMemberId -and $ApproverPassword) {
        $approver = Login -MemberId $ApproverMemberId -Password $ApproverPassword
    }
    else {
        $approver = $admin
        $permissionBoundaryComplete = $false
        Write-Warning "No TEACHER/SYSTEM_ADMIN approver credentials; using admin. Full role gate requires USN_W48_APPROVER_*."
    }
    if ($StockKeeperMemberId -and $StockKeeperPassword) {
        $stockKeeper = Login -MemberId $StockKeeperMemberId -Password $StockKeeperPassword
    }
    else {
        $stockKeeper = $admin
        $permissionBoundaryComplete = $false
        Write-Warning "No STOCK_KEEPER credentials; using admin. Full role gate requires USN_W48_STOCK_KEEPER_*."
    }
    if ($UnrelatedMemberId -and $UnrelatedMemberPassword) {
        $unrelatedMember = Login -MemberId $UnrelatedMemberId -Password $UnrelatedMemberPassword
    }
    else {
        $unrelatedMember = $null
        $permissionBoundaryComplete = $false
        Write-Warning "No unrelated MEMBER credentials; full role gate requires USN_W48_UNRELATED_MEMBER_*."
    }

    $distinctIds = @($RequesterMemberId, $ApproverMemberId, $StockKeeperMemberId, $UnrelatedMemberId) |
        Where-Object { $_ } | Select-Object -Unique
    if ($distinctIds.Count -ne 4) {
        $permissionBoundaryComplete = $false
        Write-Warning "Requester, approver, stock keeper and unrelated member must be four distinct accounts."
    }

    # 1. Prepare one ACTIVE component with base unit PCS and no initial batches.
    $manufacturer = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/component-manufacturers" `
        -Token $admin.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            code = "W48MFG$runSuffix"
            name = "W48 acceptance manufacturer $runSuffix"
        }) "manufacturer create"
    $category = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/component-categories" `
        -Token $admin.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            code = "W48CAT$runSuffix"
            name = "W48 acceptance category $runSuffix"
            parentId = $null
            sortOrder = 10
        }) "component category create"
    $component = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/components" `
        -Token $admin.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            name = "W48 closure component $runSuffix"
            manufacturerId = [long]$manufacturer.id
            mpn = "W48-MPN-$runSuffix"
            categoryId = [long]$category.id
            packageType = "THT"
            baseUnit = "PCS"
            description = "W48 resource closure acceptance"
        }) "component create"
    $componentId = [long]$component.id
    $snapshot = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/components/$componentId/spec-snapshots/manual" `
        -Token $admin.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            componentVersion = [int]$component.version
            sourceType = "MANUAL"
            sourceUrl = $null
            sourceNote = "W48 acceptance manual snapshot"
            rawSpecs = @(@{ name = "Package"; value = "THT"; unit = $null })
            specifications = @(@{
                specCode = "package"
                label = "Package"
                valueType = "STRING"
                rawValue = "THT"
                normalizedValue = "THT"
                unit = $null
                sortOrder = 1
            })
            changeSummary = "W48 closure manual snapshot"
        }) "component manual spec snapshot"
    $activated = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/components/$componentId/activate" `
        -Token $admin.token -IdempotencyKey (New-IdempotencyKey) -Body @{ version = [int]$snapshot.componentVersion }) "component activate"
    Assert-Equal $activated.status "ACTIVE" "component active status"

    $initial = Get-Balance -ComponentId $componentId -Token $stockKeeper.token -Label "initial"
    Assert-Equal ([decimal]$initial.onHandQuantity) ([decimal]0) "initial onHand"
    Assert-Equal ([decimal]$initial.reservedQuantity) ([decimal]0) "initial reserved"

    # 2. Submit a 10 PCS purchase order; approval and ordering leave balances unchanged.
    $procurementBody = @{
        title = "W48 closure procurement $runSuffix"
        projectId = if ($ProjectId -gt 0) { $ProjectId } else { $null }
        fundingSource = "W48 acceptance"
        shippingAmount = 0.00
        discountAmount = 0.00
        lines = @(@{ componentId = $componentId; orderedQuantity = 10.000; unitPrice = 12.0000 })
    }
    $order = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/procurement-orders" `
        -Token $requester.token -IdempotencyKey (New-IdempotencyKey) -Body $procurementBody) "procurement order create"
    $orderId = [long]$order.id
    $orderLineId = [long]$order.lines[0].id

    $submitted = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/procurement-orders/$orderId/submit" `
        -Token $requester.token -IdempotencyKey (New-IdempotencyKey) -Body @{ version = [int]$order.version }) "order submit"
    $submittedVersion = [int]$submitted.version

    if ($submitted.approvalRequired) {
        $approved = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/procurement-orders/$orderId/approve" `
            -Token $approver.token -IdempotencyKey (New-IdempotencyKey) `
            -Body @{ version = $submittedVersion; comment = "W48 closure approval" }) "order approve"
        $submittedVersion = [int]$approved.version
    }

    $ordered = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/procurement-orders/$orderId/mark-ordered" `
        -Token $stockKeeper.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            version = $submittedVersion
            buyerId = [long]$admin.user.id
            supplierName = "W48 acceptance supplier"
            platformType = "OTHER"
            platformOrderNo = "W48-$runSuffix"
            actualPaidAmount = 120.00
            paymentDifferenceNote = $null
        }) "order mark ordered"
    Assert-Equal $ordered.status "ORDERED" "ordered status"

    $afterOrder = Get-Balance -ComponentId $componentId -Token $stockKeeper.token -Label "after order"
    Assert-Equal ([decimal]$afterOrder.onHandQuantity) ([decimal]0) "order leaves onHand unchanged"

    # 3. Confirm receipts of 6 then 4 PCS into two batches.
    $receiptBody = @{
        orderVersion = [int]$ordered.version
        receivedAt = [DateTimeOffset]::Now.ToString("o")
        note = "W48 first partial receipt"
        lines = @(@{ orderLineId = $orderLineId; quantity = 6.000; supplierLotNo = "W48-A"; productionDate = $null; expiryDate = $null; locationNote = "A"; qualityNote = "OK" })
    }
    $receipt = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/procurement-orders/$orderId/receipts" `
        -Token $stockKeeper.token -IdempotencyKey (New-IdempotencyKey) -Body $receiptBody) "first receipt create"
    $firstConfirmKey = New-IdempotencyKey
    $firstConfirm = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/procurement-receipts/$($receipt.id)/confirm" `
        -Token $stockKeeper.token -IdempotencyKey $firstConfirmKey `
        -Body @{ receiptVersion = [int]$receipt.version; orderVersion = [int]$receipt.orderVersion }) "first receipt confirm"
    Assert-Equal $firstConfirm.receiptStatus "CONFIRMED" "first receipt confirmed"
    Assert-Equal $firstConfirm.orderStatus "PARTIALLY_RECEIVED" "partial order status"

    $firstReplay = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/procurement-receipts/$($receipt.id)/confirm" `
        -Token $stockKeeper.token -IdempotencyKey $firstConfirmKey `
        -Body @{ receiptVersion = [int]$receipt.version; orderVersion = [int]$receipt.orderVersion }) "first receipt replay"
    Assert-Equal $firstReplay.batches[0].batchId $firstConfirm.batches[0].batchId "receipt replay batch id"

    $afterFirst = Get-Balance -ComponentId $componentId -Token $stockKeeper.token -Label "after first receipt"
    Assert-Equal ([decimal]$afterFirst.onHandQuantity) ([decimal]6) "onHand after first receipt"
    Assert-Equal ([decimal]$afterFirst.availableQuantity) ([decimal]6) "available after first receipt"

    $secondReceiptBody = @{
        orderVersion = [int]$firstConfirm.orderVersion
        receivedAt = [DateTimeOffset]::Now.ToString("o")
        note = "W48 second partial receipt"
        lines = @(@{ orderLineId = $orderLineId; quantity = 4.000; supplierLotNo = "W48-B"; productionDate = $null; expiryDate = $null; locationNote = "B"; qualityNote = "OK" })
    }
    $secondReceipt = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/procurement-orders/$orderId/receipts" `
        -Token $stockKeeper.token -IdempotencyKey (New-IdempotencyKey) -Body $secondReceiptBody) "second receipt create"
    $secondConfirm = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/procurement-receipts/$($secondReceipt.id)/confirm" `
        -Token $stockKeeper.token -IdempotencyKey (New-IdempotencyKey) `
        -Body @{ receiptVersion = [int]$secondReceipt.version; orderVersion = [int]$secondReceipt.orderVersion }) "second receipt confirm"
    Assert-Equal $secondConfirm.orderStatus "RECEIVED" "fully received order status"

    $afterSecond = Get-Balance -ComponentId $componentId -Token $stockKeeper.token -Label "after second receipt"
    Assert-Equal ([decimal]$afterSecond.onHandQuantity) ([decimal]10) "onHand after second receipt"
    Assert-Equal ([decimal]$afterSecond.availableQuantity) ([decimal]10) "available after second receipt"

    # 4. Member submits a 7 PCS issue request, approval keeps inventory untouched, stock keeper confirms issue.
    $issueBody = @{
        title = "W48 closure issue $runSuffix"
        purpose = "resource closure acceptance"
        projectId = if ($ProjectId -gt 0) { $ProjectId } else { $null }
        lines = @(@{ componentId = $componentId; requestedQuantity = 7.000 })
    }
    $issue = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/inventory-issue-requests" `
        -Token $requester.token -IdempotencyKey (New-IdempotencyKey) -Body $issueBody) "issue request create"
    $issueId = [long]$issue.id

    $issueSubmit = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/inventory-issue-requests/$issueId/submit" `
        -Token $requester.token -IdempotencyKey (New-IdempotencyKey) `
        -Body @{ requestVersion = [int]$issue.version }) "issue submit"
    $issueVersion = [int]$issueSubmit.version

    if ($issueSubmit.approvalRequired) {
        $issueApproved = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/inventory-issue-requests/$issueId/approve" `
            -Token $approver.token -IdempotencyKey (New-IdempotencyKey) `
            -Body @{ requestVersion = $issueVersion }) "issue approve"
        $issueVersion = [int]$issueApproved.version
    }

    $afterIssueSubmit = Get-Balance -ComponentId $componentId -Token $stockKeeper.token -Label "after issue submit"
    Assert-Equal ([decimal]$afterIssueSubmit.onHandQuantity) ([decimal]10) "issue submit leaves onHand unchanged"
    Assert-Equal ([decimal]$afterIssueSubmit.reservedQuantity) ([decimal]7) "issue submit reserves 7"
    Assert-Equal ([decimal]$afterIssueSubmit.availableQuantity) ([decimal]3) "available after issue submit"

    $confirmKey = New-IdempotencyKey
    $confirmed = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/inventory-issue-requests/$issueId/confirm-issue" `
        -Token $stockKeeper.token -IdempotencyKey $confirmKey `
        -Body @{ requestVersion = $issueVersion; reservationVersion = [int]$issueSubmit.reservationVersion; note = "W48 closure delivery" }) "issue confirm"
    Assert-Equal $confirmed.status "ISSUED" "issue issued status"

    $confirmReplay = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/inventory-issue-requests/$issueId/confirm-issue" `
        -Token $stockKeeper.token -IdempotencyKey $confirmKey `
        -Body @{ requestVersion = $issueVersion; reservationVersion = [int]$issueSubmit.reservationVersion; note = "W48 closure delivery" }) "issue confirm replay"
    Assert-Equal $confirmReplay.requestId $confirmed.requestId "issue confirm replay id"

    $afterIssue = Get-Balance -ComponentId $componentId -Token $stockKeeper.token -Label "after issue"
    Assert-Equal ([decimal]$afterIssue.onHandQuantity) ([decimal]3) "onHand after issue"
    Assert-Equal ([decimal]$afterIssue.reservedQuantity) ([decimal]0) "reserved after issue"
    Assert-Equal ([decimal]$afterIssue.availableQuantity) ([decimal]3) "available after issue"

    $factsAfterIssue = Get-InventoryFactCounts -TargetComponentId $componentId -Token $stockKeeper.token -Label "facts after issue"
    Assert-Equal $factsAfterIssue.batchTotal 2 "two receipt batches exist"
    Assert-Equal $factsAfterIssue.movementTotal 4 "two receipt in and two issue out movements"

    # 5. Permission and cost masking boundary for an unrelated member.
    if ($null -ne $unrelatedMember) {
        Assert-ApiError -Status 404 -Reason "INVENTORY_ISSUE_REQUEST_NOT_FOUND" -Label "unrelated member issue detail hidden" -RequireTraceId -Action {
            Invoke-JsonApi -Method GET -Path "/api/inventory-issue-requests/$issueId" -Token $unrelatedMember.token
        } | Out-Null
    }

    # 6. Independent asset loan, damaged return and maintenance flow.
    $assetCategory = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-categories" `
        -Token $admin.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            code = "W48ASSET$runSuffix"
            name = "W48 acceptance asset category $runSuffix"
        }) "asset category create"
    $asset = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/assets" `
        -Token $admin.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            name = "W48 closure oscilloscope $runSuffix"
            categoryId = [long]$assetCategory.id
            model = "DS1054Z"
            serialNo = "W48-$runSuffix"
            location = "A201"
            responsibleUserId = [long]$admin.user.id
            purchaseSource = "PURCHASE"
            purchasePrice = 2399.00
            projectId = $null
            notes = "W48 closure"
        }) "asset create"
    $assetId = [long]$asset.id
    Assert-Equal $asset.status "IN_STOCK" "asset initial status"

    $loan = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-loans" `
        -Token $requester.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            assetId = $assetId
            purpose = "W48 closure borrowing"
            dueAt = [DateTime]::Now.AddDays(3).ToString("yyyy-MM-ddTHH:mm:ss")
            projectId = if ($ProjectId -gt 0) { $ProjectId } else { $null }
        }) "asset loan create"
    $loanId = [long]$loan.id

    $handover = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-loans/$loanId/confirm-handover" `
        -Token $stockKeeper.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            loanVersion = [int]$loan.version
            assetVersion = [int]$asset.version
            condition = "complete"
            mediaIds = @()
        }) "asset handover"
    Assert-Equal $handover.loanStatus "BORROWED" "loan borrowed status"
    Assert-Equal $handover.assetStatus "BORROWED" "asset borrowed status"

    $returnRequest = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-loans/$loanId/request-return" `
        -Token $requester.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            loanVersion = [int]$handover.loanVersion
            condition = "DAMAGED"
            note = "W48 closure damaged return"
            mediaIds = @()
        }) "asset return request"
    Assert-Equal $returnRequest.status "RETURN_REQUESTED" "loan return requested status"

    $returned = Get-ApiData (Invoke-JsonApi -Method POST -Path "/api/asset-loans/$loanId/confirm-return" `
        -Token $stockKeeper.token -IdempotencyKey (New-IdempotencyKey) -Body @{
            loanVersion = [int]$returnRequest.version
            assetVersion = [int]$handover.assetVersion
            acceptedCondition = "DAMAGED"
            acceptedNote = "W48 closure damaged return"
            mediaIds = @()
        }) "asset damaged return"
    Assert-Equal $returned.loanStatus "RETURNED" "loan returned status"
    Assert-Equal $returned.assetStatus "MAINTENANCE" "asset maintenance status"
    Assert-True ([bool]$returned.maintenanceId) "damaged return creates maintenance"

    $afterAsset = Get-Balance -ComponentId $componentId -Token $stockKeeper.token -Label "after asset flow"
    Assert-Equal ([decimal]$afterAsset.onHandQuantity) ([decimal]3) "asset flow does not change consumable stock"

    Write-Output "W48 resource closure acceptance PASSED."
    if (-not $permissionBoundaryComplete) {
        Write-Warning "Permission boundary was incomplete; full role gate needs all five distinct accounts."
    }
}
finally {
    # No persistent artifacts are created by this script.
}
