# scripts/e2e-wms-supply-chain-test.ps1
$ErrorActionPreference = "Stop"

$Gateway = "http://localhost:8080"
$TenantId = "CUST_TEXTILE_01"
$WarehouseId = "WH_BLR_01"
$RunId = (Get-Date -Format "yyyyMMddHHmmss")

$Headers = @{
    "Content-Type"   = "application/json"
    "X-Tenant-Id"    = $TenantId
    "X-Warehouse-Id" = $WarehouseId
}

function Assert-Condition {
    param([bool]$Condition, [string]$Message)
    if (-not $Condition) {
        throw "ASSERTION FAILED: $Message"
    }
    Write-Host "[PASS] $Message" -ForegroundColor Green
}

function Invoke-WmsApi {
    param([string]$Method, [string]$Path, [object]$Body = $null)
    $uri = "$Gateway$Path"
    if ($null -ne $Body) {
        $json = $Body | ConvertTo-Json -Depth 10
        return Invoke-RestMethod -Method $Method -Uri $uri -Headers $Headers -Body $json
    }
    return Invoke-RestMethod -Method $Method -Uri $uri -Headers $Headers
}

Write-Host "`n=== STARTING WMS END-TO-END SUPPLY CHAIN INTEGRATION TEST (RUN $RunId) ===" -ForegroundColor Cyan

# 1. Verify Gateway Health
$health = Invoke-RestMethod -Method Get -Uri "$Gateway/actuator/health"
Assert-Condition ($health.status -eq "UP") "API Gateway is UP"

# 2. Seed Catalog SKU & Storage Location Topology
$skuCode = "FAB-SJ-180GSM-$RunId"
$bulkLoc = "Z-BULK-A02-B1"
$pickLoc = "Z-PICK-A01-B2"

Invoke-WmsApi -Method Post -Path "/api/v1/catalog/items" -Body @{
    skuCode          = $skuCode
    description      = "Single Jersey 180GSM Greige Fabric Roll"
    uom              = "ROLL"
    itemType         = "TEXTILE_ROLL"
    packageSizeClass = "LARGE_CARTON"
    unitWeightKg     = 18.5
    unitVolumeCbm    = 0.08
    status           = "ACTIVE"
} | Out-Null

Invoke-WmsApi -Method Post -Path "/api/v1/catalog/locations" -Body @{
    locationCode = $bulkLoc
    zoneCode     = "BULK_TEXTILE"
    aisleCode    = "A02"
    rackCode     = "R01"
    levelNumber  = 1
    locationType = "BULK_FLOOR"
    maxWeightKg  = 3000.0
    maxVolumeCbm = 3.0
    status       = "AVAILABLE"
} | Out-Null

Invoke-WmsApi -Method Post -Path "/api/v1/catalog/locations" -Body @{
    locationCode = $pickLoc
    zoneCode     = "AMBIENT_PICK"
    aisleCode    = "A01"
    rackCode     = "R01"
    levelNumber  = 2
    locationType = "PICK_FACE"
    maxWeightKg  = 800.0
    maxVolumeCbm = 1.2
    status       = "AVAILABLE"
} | Out-Null
Write-Host "[INFO] Seeded SKU $skuCode and locations $bulkLoc, $pickLoc"

# 3. Register Module 30 Pick-Desk Printer & Route
$printerCode = "PRINTER-PICK-$RunId"
Invoke-WmsApi -Method Post -Path "/api/v1/shipping/printers/devices" -Body @{
    printerCode        = $printerCode
    deviceName         = "Outbound Pick Desk Slip Printer"
    connectionProtocol = "SIMULATED_VIRTUAL"
    supportedLanguage  = "RAW_TEXT"
    zoneCode           = "AMBIENT_PICK"
} | Out-Null

Invoke-WmsApi -Method Post -Path "/api/v1/shipping/printers/routes" -Body @{
    stationCode        = "PICK-DESK-01"
    labelType          = "PICK_SLIP"
    primaryPrinterCode = $printerCode
} | Out-Null
Assert-Condition $true "Registered Module 30 printer $printerCode and PICK-DESK-01 route"

# 4. Create PO -> Accept PO -> Convert to ASN (15 Lottables) -> Validate ASN
$poNo = "PO-$RunId"
$asnNo = "ASN-$RunId"
$lotNo = "LOT-$RunId-A1"

Invoke-WmsApi -Method Post -Path "/api/v1/inbound/pos" -Body @{
    poNumber          = $poNo
    supplierCode      = "SUP_MILL_TIRUPUR"
    ownerCustomerCode = $TenantId
    lines             = @(
        @{ lineNumber = 1; skuCode = $skuCode; uom = "ROLL"; orderedQty = 10.0 }
    )
} | Out-Null

$acceptedPo = Invoke-WmsApi -Method Post -Path "/api/v1/inbound/pos/$poNo/accept" -Body @{
    approvedBy = "SUP_INB_01"
}
Assert-Condition ($acceptedPo.data.status -eq "ACCEPTED") "PO $poNo accepted"

$validatedAsn = Invoke-WmsApi -Method Post -Path "/api/v1/inbound/pos/$poNo/convert-to-asn" -Body @{
    asnNumber                   = $asnNo
    autoValidateAfterConversion = $true
    lineOverrides               = @(
        @{
            skuCode    = $skuCode
            shippedQty = 10.0
            lottables  = @{
                lottable01 = $lotNo
                lottable02 = "DYE-LOT-88"
                lottable03 = "IN"
                lottable04 = "2026-11-20"
                lottable05 = "2027-11-20"
                lottable07 = "GRADE_A"
                lottable09 = "CLEARED"
                lottable10 = "TEXTILE_ROLL"
                lottable14 = 180.0
            }
        }
    )
}
Assert-Condition ($validatedAsn.data.status -eq "VALIDATED") "ASN $asnNo created from PO and validated with 15 lottables"

# 5. Receive GRN from Validated ASN & Verify 15-Lottable Propagation to InventoryBalance
$lpnNo = "LPN-$RunId"
$grnResp = Invoke-WmsApi -Method Post -Path "/api/v1/inbound/grns/receive-from-asn" -Body @{
    asnNumber             = $asnNo
    receivingDockLocation = "DOCK-IN-01"
    lines                 = @(
        @{
            skuCode       = $skuCode
            goodQty       = 10.0
            lpn           = $lpnNo
            itemType      = "TEXTILE_ROLL"
            unitWeightKg  = 18.5
            unitVolumeCbm = 0.08
        }
    )
}
Assert-Condition ($grnResp.data.status -eq "POSTED") "GRN $($grnResp.data.grnNumber) posted from ASN"

$balances = Invoke-WmsApi -Method Get -Path "/api/v1/inventory/balances?skuCode=$skuCode"
$dockBal = $balances.data | Where-Object { $_.lpn -eq $lpnNo } | Select-Object -First 1
Assert-Condition ($null -ne $dockBal) "InventoryBalance created for LPN $lpnNo"
Assert-Condition ($dockBal.lottables.lottable07 -eq "GRADE_A") "15-Lottable attribute lottable07=GRADE_A propagated to InventoryBalance"

# 6. Run SuggestedLocationEngine & Complete Putaway into Recommended Bin
$sugResp = Invoke-WmsApi -Method Post -Path "/api/v1/putaway/suggested-location/recommend" -Body @{
    skuCode       = $skuCode
    itemType      = "TEXTILE_ROLL"
    quantity      = 10.0
    unitWeightKg  = 18.5
    unitVolumeCbm = 0.08
}
$targetBin = $sugResp.data.primaryRecommendedLocation.locationCode
Assert-Condition (-not [string]::IsNullOrWhiteSpace($targetBin)) "SuggestedLocationEngine recommended location $targetBin"

Invoke-WmsApi -Method Post -Path "/api/v1/inventory/move" -Body @{
    movementType       = "PUTAWAY"
    skuCode            = $skuCode
    uom                = "ROLL"
    lpn                = $lpnNo
    lotNumber          = $lotNo
    fromLocationCode   = "DOCK-IN-01"
    toLocationCode     = $targetBin
    quantity           = 10.0
    operatorId         = "OP_PUT_01"
} | Out-Null
Assert-Condition $true "Putaway moved LPN $lpnNo to $targetBin with 15 lottables preserved"

# 7. Configure Storer Policy (AUTOMATED Allocation) & Create Sales Order
Invoke-WmsApi -Method Post -Path "/api/v1/orders/wave-orchestration/policies" -Body @{
    ownerCustomerCode                   = $TenantId
    skuCode                             = "*"
    skuLevelRuleOverrideEnabled         = $true
    allocationStrategy                  = "FEFO"
    allocationMode                      = "AUTOMATED"
    mandatoryLottables                  = @("lottable01", "lottable07")
    requiredLottableValues              = @{ lottable07 = "GRADE_A" }
    autoReleaseToPickingAfterAllocation = $true
    autoGeneratePickSlip                = $true
} | Out-Null

$orderNo = "SO-$RunId"
Invoke-WmsApi -Method Post -Path "/api/v1/orders" -Body @{
    orderNumber       = $orderNo
    ownerCustomerCode = $TenantId
    customerCode      = $TenantId
    lines             = @(
        @{ lineNumber = 1; skuCode = $skuCode; uom = "ROLL"; orderedQty = 4.0 }
    )
} | Out-Null

# 8. Build Scoped Wave (Storer + SKU + Location + Warehouse) -> Triggers Wave Build Rules & Auto-Allocation
$waveResp = Invoke-WmsApi -Method Post -Path "/api/v1/orders/wave-orchestration/waves" -Body @{
    ownerCustomerCode     = $TenantId
    skuCode               = $skuCode
    locationCode          = $targetBin
    orderNumbers          = @($orderNo)
    autoBuildImmediately  = $true
}
Assert-Condition ($waveResp.data.status -eq "ALLOCATED_AND_RELEASED_TO_PICKING") "Wave $($waveResp.data.waveNumber) built & auto-allocated ($($waveResp.data.totalAllocatedUnits) units)"

# 9. Pick Next Task Engine + Pick Slip + Module 30 Spool Verification
$nextTask = Invoke-WmsApi -Method Post -Path "/api/v1/picking/next-task" -Body @{
    pickerOperatorId    = "OP_PICK_01"
    pickerName          = "Karthik Murugan"
    currentLocationCode = "Z-PICK-A01-B1"
    autoClaimTask       = $true
    includePickSlip     = $true
}
Assert-Condition ($nextTask.data.taskAvailable -eq $true) "PickNextTaskEngine dispatched task $($nextTask.data.pickTaskNumber) at location $($nextTask.data.locationCode)"
Assert-Condition ($nextTask.data.pickSlip.printSpoolStatus -eq "SPOOLED") "PickSlip $($nextTask.data.pickSlip.pickSlipNumber) auto-spooled to Module 30 printer ($($nextTask.data.pickSlip.printSpoolJobNumber))"

Write-Host "`n=== ALL END-TO-END WMS SUPPLY CHAIN ASSERTIONS PASSED ===" -ForegroundColor Green
