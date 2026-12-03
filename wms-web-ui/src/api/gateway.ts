// API client that routes through wms-api-gateway (localhost:8080)
// All paths are proxied by Spring Cloud Gateway to the appropriate backend service.

const DEFAULT_TENANT_ID = 'CUST_TEXTILE_01'
const DEFAULT_WAREHOUSE_ID = 'WH_BLR_01'

const BASE = import.meta.env.VITE_API_BASE || '' // empty => uses Vite proxy -> gateway:8080

export function getWmsContext(): { tenantId: string; warehouseId: string } {
    const tenantId =
        (typeof window !== 'undefined' && window.localStorage.getItem('wms_tenant_id')) || DEFAULT_TENANT_ID
    const warehouseId =
        (typeof window !== 'undefined' && window.localStorage.getItem('wms_warehouse_id')) || DEFAULT_WAREHOUSE_ID
    return { tenantId, warehouseId }
}

export function setWmsContext(tenantId: string, warehouseId: string): void {
    if (typeof window !== 'undefined') {
        window.localStorage.setItem('wms_tenant_id', tenantId.trim() || DEFAULT_TENANT_ID)
        window.localStorage.setItem('wms_warehouse_id', warehouseId.trim() || DEFAULT_WAREHOUSE_ID)
        window.dispatchEvent(new Event('wms-context-changed'))
    }
}

async function request<T>(path: string, options?: RequestInit): Promise<T> {
    const ctx = getWmsContext()
    const res = await fetch(`${BASE}${path}`, {
        ...options,
        headers: {
            'Content-Type': 'application/json',
            'X-Tenant-Id': ctx.tenantId,
            'X-Warehouse-Id': ctx.warehouseId,
            ...(options?.headers as Record<string, string> | undefined),
        },
    })

    if (!res.ok) {
        const text = await res.text().catch(() => '')
        throw new Error(`HTTP ${res.status}: ${path} — ${text.slice(0, 240)}`)
    }

    const text = await res.text()
    if (!text) return undefined as unknown as T
    try {
        const json = JSON.parse(text)
        return (json && typeof json === 'object' && 'data' in json ? json.data : json) as T
    } catch {
        return text as unknown as T
    }
}

// ── Inventory APIs ──────────────────────────────────────────────
export const inventoryApi = {
    balances: (params?: { skuCode?: string; locationCode?: string; lpn?: string }) => {
        const qs = new URLSearchParams()
        if (params?.skuCode) qs.set('skuCode', params.skuCode)
        if (params?.locationCode) qs.set('locationCode', params.locationCode)
        if (params?.lpn) qs.set('lpn', params.lpn)
        const qStr = qs.toString()
        return request<InventoryBalance[]>(`/api/v1/inventory/balances${qStr ? `?${qStr}` : ''}`)
    },

    summary: (skuCode: string) =>
        request<SkuAvailabilitySummary>(`/api/v1/inventory/summary/${encodeURIComponent(skuCode)}`),

    candidates: (skuCode: string, strategy = 'FEFO') =>
        request<InventoryBalance[]>(`/api/v1/inventory/candidates/${encodeURIComponent(skuCode)}?strategy=${strategy}`),

    ledger: (params?: { skuCode?: string; lpn?: string }) => {
        const qs = new URLSearchParams()
        if (params?.skuCode) qs.set('skuCode', params.skuCode)
        if (params?.lpn) qs.set('lpn', params.lpn)
        const qStr = qs.toString()
        return request<InventoryTransaction[]>(`/api/v1/inventory/ledger${qStr ? `?${qStr}` : ''}`)
    },

    moveStock: (body: StockMovementRequest) =>
        request<InventoryBalance>(`/api/v1/inventory/move`, { method: 'POST', body: JSON.stringify(body) }),

    bookInboundReceipt: (body: InboundReceiptBody) =>
        request<InventoryBalance>(`/api/v1/inventory/receipts/inbound`, {
            method: 'POST',
            body: JSON.stringify(body),
        }),

    reserveStock: (body: StockReservationRequest) =>
        request<InventoryBalance>(`/api/v1/inventory/reserve`, { method: 'POST', body: JSON.stringify(body) }),

    blockStock: (body: StockBlockRequest) =>
        request<InventoryBalance>(`/api/v1/inventory/block`, { method: 'POST', body: JSON.stringify(body) }),
}

// ── Catalog APIs ────────────────────────────────────────────────
export const catalogApi = {
    createItem: (body: CreateItemRequest) =>
        request<{ skuCode: string }>(`/api/v1/catalog/items`, {
            method: 'POST',
            body: JSON.stringify(body),
        }),

    createLocation: (body: CreateLocationRequest) =>
        request<{ locationCode: string }>(`/api/v1/catalog/locations`, {
            method: 'POST',
            body: JSON.stringify(body),
        }),
}

// ── Putaway / Suggested Location APIs ───────────────────────────
export const putawayApi = {
    suggestLocation: (body: SuggestLocationRequest) =>
        request<SuggestedLocationResponse>(`/api/v1/putaway/suggested-location/recommend`, {
            method: 'POST',
            body: JSON.stringify(body),
        }),
}

// ── Order / Wave Orchestrator APIs ──────────────────────────────
export const orderApi = {
    createOrder: (body: CreateSalesOrderRequest) =>
        request<Record<string, unknown>>(`/api/v1/orders`, {
            method: 'POST',
            body: JSON.stringify(body),
        }),

    validateOrder: (orderNumber: string) =>
        request<OrderValidationResponse>(
            `/api/v1/orders/wave-orchestration/orders/${encodeURIComponent(orderNumber)}/validate`,
            { method: 'POST' }
        ),

    resubmitOrder: (orderNumber: string, updates: Record<string, unknown>) =>
        request<OrderValidationResponse>(
            `/api/v1/orders/wave-orchestration/orders/${encodeURIComponent(orderNumber)}/resubmit`,
            {
                method: 'PUT',
                body: JSON.stringify(updates),
            }
        ),
}

export const waveApi = {
    createWave: (body: CreateScopedWaveRequest) =>
        request<WaveBuildExecutionRecord>(`/api/v1/orders/wave-orchestration/waves`, {
            method: 'POST',
            body: JSON.stringify(body),
        }),

    buildWave: (waveNumber: string, operatorId = 'WAVE_PLANNER_01') =>
        request<WaveBuildExecutionRecord>(
            `/api/v1/orders/wave-orchestration/waves/${encodeURIComponent(waveNumber)}/build`,
            { method: 'POST', body: JSON.stringify({ operatorId }) }
        ),

    allocateWave: (waveNumber: string, operatorId = 'WAVE_PLANNER_01') =>
        request<WaveBuildExecutionRecord>(
            `/api/v1/orders/wave-orchestration/waves/${encodeURIComponent(waveNumber)}/allocate`,
            { method: 'POST', body: JSON.stringify({ operatorId }) }
        ),

    unallocateWave: (waveNumber: string, operatorId = 'WAVE_PLANNER_01') =>
        request<WaveBuildExecutionRecord>(
            `/api/v1/orders/wave-orchestration/waves/${encodeURIComponent(waveNumber)}/unallocate`,
            { method: 'POST', body: JSON.stringify({ operatorId }) }
        ),

    releaseWave: (waveNumber: string, operatorId = 'WAVE_PLANNER_01') =>
        request<WaveBuildExecutionRecord>(
            `/api/v1/orders/wave-orchestration/waves/${encodeURIComponent(waveNumber)}/release`,
            { method: 'POST', body: JSON.stringify({ operatorId }) }
        ),

    upsertPolicy: (body: UpsertStorerPolicyRequest) =>
        request<StorerWaveAllocationPolicy>(`/api/v1/orders/wave-orchestration/policies`, {
            method: 'POST',
            body: JSON.stringify(body),
        }),

    listPolicies: () =>
        request<StorerWaveAllocationPolicy[]>(`/api/v1/orders/wave-orchestration/policies`),

    listWaves: () =>
        request<WaveBuildExecutionRecord[]>(`/api/v1/orders/wave-orchestration/waves`),
}

// ── Picking & RDT Execution APIs ────────────────────────────────
export const pickingApi = {
    nextTask: (body: PickNextTaskRequest) =>
        request<PickNextTaskResponse>(`/api/v1/picking/next-task`, {
            method: 'POST',
            body: JSON.stringify(body),
        }),

    confirmRdtPick: (
        pickTaskNumber: string,
        body: RdtPickConfirmRequest,
        idempotencyKey?: string
    ) =>
        request<Record<string, unknown>>(
            `/api/v1/picking/rdt/tasks/${encodeURIComponent(pickTaskNumber)}/confirm`,
            {
                method: 'POST',
                headers: idempotencyKey ? { 'X-Idempotency-Key': idempotencyKey } : undefined,
                body: JSON.stringify(body),
            }
        ),

    sortPackAndStage: (orderNumber: string, body: SortPackStageRequest) =>
        request<SortPackStageResponse>(
            `/api/v1/picking/rdt/orders/${encodeURIComponent(orderNumber)}/sort-pack-stage`,
            {
                method: 'POST',
                body: JSON.stringify(body),
            }
        ),

    generatePickSlip: (body: GeneratePickSlipRequest) =>
        request<PickSlipDocument>(`/api/v1/picking/pickslips/generate`, {
            method: 'POST',
            body: JSON.stringify(body),
        }),

    listPickSlips: (status?: string) => {
        const qs = status ? `?status=${encodeURIComponent(status)}` : ''
        return request<PickSlipDocument[]>(`/api/v1/picking/pickslips${qs}`)
    },

    getPickSlip: (pickSlipNumber: string) =>
        request<PickSlipDocument>(`/api/v1/picking/pickslips/${encodeURIComponent(pickSlipNumber)}`),

    handoverPickSlip: (pickSlipNumber: string, pickerOperatorId: string) =>
        request<PickSlipDocument>(
            `/api/v1/picking/pickslips/${encodeURIComponent(pickSlipNumber)}/handover`,
            { method: 'POST', body: JSON.stringify({ pickerOperatorId }) }
        ),
}

// ── Shipping, Load / MBOL & Printer APIs ────────────────────────
export const shippingApi = {
    registerPrinter: (body: RegisterPrinterRequest) =>
        request<{ printerCode: string }>(`/api/v1/shipping/printers/devices`, {
            method: 'POST',
            body: JSON.stringify(body),
        }),

    routePrinter: (body: RoutePrinterRequest) =>
        request<{ stationCode: string }>(`/api/v1/shipping/printers/routes`, {
            method: 'POST',
            body: JSON.stringify(body),
        }),

    listPrinters: () =>
        request<PrinterDevice[]>(`/api/v1/shipping/printers/devices`),

    listJobs: (status?: string, printerCode?: string) => {
        const qs = new URLSearchParams()
        if (status) qs.set('status', status)
        if (printerCode) qs.set('printerCode', printerCode)
        const qStr = qs.toString()
        return request<PrintSpoolJob[]>(`/api/v1/shipping/printers/jobs${qStr ? `?${qStr}` : ''}`)
    },

    generateLoadAndMbol: (body: GenerateLoadMbolRequest) =>
        request<OutboundLoadRecord>(`/api/v1/shipping/dispatch-lifecycle/loads`, {
            method: 'POST',
            body: JSON.stringify(body),
        }),

    confirmShipment: (loadNumber: string, body: ShipConfirmRequest) =>
        request<OutboundLoadRecord>(
            `/api/v1/shipping/dispatch-lifecycle/loads/${encodeURIComponent(loadNumber)}/ship-confirm`,
            {
                method: 'POST',
                body: JSON.stringify(body),
            }
        ),
}

// ── Inbound PO -> ASN -> Editable Receipt -> Finalize APIs ──────
export const inboundApi = {
    createPo: (body: CreatePoRequest) =>
        request<{ poNumber: string }>(`/api/v1/inbound/pos`, {
            method: 'POST',
            body: JSON.stringify(body),
        }),

    acceptPo: (poNumber: string, body: AcceptPoRequest) =>
        request<Record<string, unknown>>(`/api/v1/inbound/pos/${encodeURIComponent(poNumber)}/accept`, {
            method: 'POST',
            body: JSON.stringify(body),
        }),

    convertPoToAsn: (poNumber: string, body: ConvertPoToAsnRequest) =>
        request<Record<string, unknown>>(`/api/v1/inbound/pos/${encodeURIComponent(poNumber)}/convert-to-asn`, {
            method: 'POST',
            body: JSON.stringify(body),
        }),

    createReceiptFromAsn: (asnNumber: string, body?: { dockLocationCode?: string; operatorId?: string }) =>
        request<InboundReceiptRecord>(`/api/v1/inbound/receipts/from-asn/${encodeURIComponent(asnNumber)}`, {
            method: 'POST',
            body: JSON.stringify(body ?? {}),
        }),

    editReceiptLine: (
        receiptNumber: string,
        lineNumber: number,
        body: {
            receivedGoodQty?: number
            receivedDamagedQty?: number
            lpn?: string
            dispositionStatus?: string
        }
    ) =>
        request<InboundReceiptDetailLine>(
            `/api/v1/inbound/receipts/${encodeURIComponent(receiptNumber)}/lines/${lineNumber}`,
            {
                method: 'PATCH',
                body: JSON.stringify(body),
            }
        ),

    finalizeReceipt: (receiptNumber: string, finalizedBy = 'OP_RCV_SUP') =>
        request<InboundReceiptRecord>(
            `/api/v1/inbound/receipts/${encodeURIComponent(receiptNumber)}/finalize`,
            {
                method: 'POST',
                body: JSON.stringify({ finalizedBy }),
            }
        ),

    receiveGrnFromAsn: (body: ReceiveGrnFromAsnRequest) =>
        request<Record<string, unknown>>(`/api/v1/inbound/grns/receive-from-asn`, {
            method: 'POST',
            body: JSON.stringify(body),
        }),
}

// ── Warehouse AI Copilot APIs ───────────────────────────────────
export const copilotApi = {
    chat: (body: CopilotChatRequest) =>
        request<CopilotChatResponse>(`/api/v1/copilot/chat`, {
            method: 'POST',
            body: JSON.stringify(body),
        }),

    executeAction: (body: CopilotExecuteActionRequest) =>
        request<Record<string, unknown>>(`/api/v1/copilot/actions/execute`, {
            method: 'POST',
            body: JSON.stringify(body),
        }),
}

// ═══════════════════════════════════════════════════════════════
// Types
// ═══════════════════════════════════════════════════════════════

export interface InventoryBalance {
    id?: string
    tenantId?: string
    warehouseId?: string
    lotxlocxid?: string
    locationCode: string
    lpn: string
    skuCode: string
    uom: string
    ownerCustomerCode?: string
    lotNumber: string
    expiryDate?: string
    stockStatus: string
    onHandQty: number
    availableQty: number
    reservedQty: number
    blockedQty: number
    lottables?: Record<string, string | number>
    createdAt?: string
    lastMovementAt?: string
}

export interface SkuAvailabilitySummary {
    skuCode: string
    totalOnHandQty: number
    totalAvailableQty: number
    totalReservedQty: number
    totalBlockedQty: number
    activeLocationCount: number
    activeLpnCount: number
}

export interface InventoryTransaction {
    transactionNumber: string
    transactionType: string
    skuCode: string
    quantity: number
    fromLocationCode?: string
    toLocationCode?: string
    reasonCode?: string
    occurredAt?: string
}

export interface StockMovementRequest {
    movementType: string
    skuCode: string
    uom: string
    lpn: string
    lotNumber?: string
    fromLocationCode: string
    toLocationCode: string
    quantity: number
    operatorId?: string
    referenceDocumentType?: string
    referenceDocumentNumber?: string
}

export interface InboundReceiptBody {
    sourceDocType?: string
    sourceDocNumber?: string
    ownerCustomerCode?: string
    locationCode: string
    lpn: string
    skuCode: string
    uom?: string
    lotNumber?: string
    expiryDate?: string
    goodQty: number
    damagedQty?: number
    dispositionStatus?: string
    performedBy?: string
    lottables?: Record<string, string | number>
}

export interface StockReservationRequest {
    orderNumber?: string
    skuCode: string
    uom: string
    locationCode: string
    lpn: string
    lotNumber?: string
    quantity: number
    operatorId?: string
}

export interface StockBlockRequest {
    skuCode: string
    uom: string
    locationCode: string
    lpn: string
    lotNumber?: string
    quantity: number
    holdStatus: string
    reasonCode?: string
    operatorId?: string
}

export interface CreateItemRequest {
    skuCode: string
    description: string
    uom: string
    itemType: string
    packageSizeClass: string
    unitWeightKg: number
    unitVolumeCbm: number
    status: string
}

export interface CreateLocationRequest {
    locationCode: string
    zoneCode: string
    aisleCode?: string
    rackCode?: string
    levelNumber?: number
    locationType: string
    maxWeightKg: number
    maxVolumeCbm: number
    status: string
}

export interface SuggestLocationRequest {
    skuCode: string
    itemType: string
    quantity: number
    unitWeightKg?: number
    unitVolumeCbm?: number
    packageSizeClass?: string
}

export interface SuggestedLocationCandidate {
    rank: number
    locationCode: string
    zoneCode: string
    matchScore: number
    ergonomicTier?: string
    remainingWeightCapacityKg?: number
    remainingVolumeCapacityCbm?: number
    selectionReason?: string
}

export interface SuggestedLocationResponse {
    suggestionId: string
    skuCode?: string
    itemType?: string
    requestedQuantity?: number
    totalIncomingWeightKg?: number
    totalIncomingVolumeCbm?: number
    primaryRecommendedLocation: SuggestedLocationCandidate
    alternativeLocations: SuggestedLocationCandidate[]
    skuVelocityClass?: string
}

export interface CreateSalesOrderRequest {
    orderNumber: string
    ownerCustomerCode: string
    customerCode: string
    lines: Array<{
        lineNumber: number
        skuCode: string
        uom: string
        orderedQty: number
        requestedLottables?: Record<string, string>
    }>
}

export interface OrderValidationResponse {
    orderNumber: string
    ownerCustomerCode?: string
    status: 'VALIDATED' | 'VALIDATION_REJECTED' | string
    validationErrors?: string[]
}

export interface CreateScopedWaveRequest {
    ownerCustomerCode: string
    skuCode: string
    locationCode?: string
    orderNumbers?: string[]
    waveNumber?: string
    autoBuildImmediately?: boolean
    operatorId?: string
}

export interface UpsertStorerPolicyRequest {
    ownerCustomerCode: string
    skuCode?: string
    allocationStrategy?: string
    allocationMode: string
    mandatoryLottables?: string[]
    requiredLottableValues?: Record<string, string>
    strictLottableOrderMatch?: boolean
    generateLoadBeforePicking?: boolean
    requireOrderSorting?: boolean
    autoReleaseToPickingAfterAllocation?: boolean
    autoGeneratePickSlip?: boolean
    skuLevelRuleOverrideEnabled?: boolean
}

export interface StorerWaveAllocationPolicy {
    id?: string
    tenantId?: string
    warehouseId?: string
    ownerCustomerCode: string
    skuCode: string
    allocationMode: string
    allocationStrategy: string
    skuLevelRuleOverrideEnabled?: boolean
    generateLoadBeforePicking?: boolean
    requireOrderSorting?: boolean
    mandatoryLottables?: string[]
    requiredLottableValues?: Record<string, string>
    active: boolean
}

export interface RuleCheckResult {
    ruleCode: string
    ruleDescription?: string
    passed: boolean
    details?: string
}

export interface AllocatedWaveLine {
    orderNumber: string
    skuCode: string
    locationCode: string
    lpn?: string
    lotNumber?: string
    allocatedQty: number
    pickTaskNumber?: string
    lottables?: Record<string, string | number>
}

export interface WaveBuildExecutionRecord {
    id?: string
    waveNumber: string
    ownerCustomerCode: string
    filterSkuCode: string
    filterLocationCode: string
    appliedPolicyScope?: string
    status: string
    allocationMode: string
    allocationStrategy?: string
    totalRequestedWaveUnits: number
    eligibleInventoryUnitsFound: number
    totalAllocatedUnits: number
    includedOrderNumbers: string[]
    waveBuildRuleResults?: RuleCheckResult[]
    allocatedLines?: AllocatedWaveLine[]
    builtAt?: string
    allocatedAt?: string
}

export interface PickNextTaskRequest {
    pickerOperatorId: string
    pickerName?: string
    currentLocationCode: string
    autoClaimTask?: boolean
    includePickSlip?: boolean
    waveNumber?: string
    preferredZoneCode?: string
}

export interface PickNextTaskResponse {
    taskAvailable: boolean
    pickTaskNumber?: string
    locationCode?: string
    sourceLpn?: string
    lotNumber?: string
    skuCode?: string
    uom?: string
    quantityToPick?: number
    waveNumber?: string
    orderNumber?: string
    priority?: string
    taskStatus?: string
    estimatedWalkDistanceMeters?: number
    pickSlip?: PickSlipDocument
    message?: string
}

export interface RdtPickConfirmRequest {
    scannedLocationCode?: string
    scannedLpn?: string
    scannedSkuCode?: string
    pickedQty?: number
    pickerOperatorId?: string
    requiresSorting?: boolean
}

export interface SortPackStageRequest {
    cartonLpn?: string
    stagingLaneCode?: string
    sortedViaPtl?: boolean
    lpn?: string
    skuCode?: string
    lotNumber?: string
    uom?: string
    fromLocationCode?: string
    quantity?: number
}

export interface SortPackStageResponse {
    orderNumber: string
    cartonLpn: string
    sortedViaFn805Ptl: boolean
    stagingLaneCode: string
    inventoryMovedToStaging?: boolean
    packStatus: string
}

export interface PickSlipLine {
    walkSequence: number
    pickTaskNumber: string
    orderNumber: string
    locationCode: string
    skuCode: string
    skuDescription?: string
    quantityToPick: number
    lotNumber?: string
    sourceLpn?: string
    lpn?: string
    uom?: string
    aisleCode?: string
}

export interface PickSlipDocument {
    id?: string
    pickSlipNumber: string
    slipType: string
    waveNumber?: string
    orderNumber?: string
    assignedPickerId?: string
    assignedPickerName?: string
    totalPickLines: number
    totalUnitsToPick: number
    distinctAislesCount?: number
    lines: PickSlipLine[]
    printSpoolStatus?: string
    printSpoolJobNumber?: string
    assignedPrinterCode?: string
    printableHandoverSheet?: string
    status?: string
    generatedAt?: string
}

export interface GeneratePickSlipRequest {
    waveNumber?: string
    orderNumber?: string
    pickTaskNumbers?: string[]
    assignedPickerId?: string
    assignedPickerName?: string
    autoSpoolToPrinter?: boolean
    autoAssignOpenTasksToPicker?: boolean
    printWorkstationId?: string
    slipType?: string
    targetStagingOrPackStation?: string
}

export interface RegisterPrinterRequest {
    printerCode: string
    deviceName: string
    connectionProtocol: string
    supportedLanguage: string
    zoneCode: string
}

export interface RoutePrinterRequest {
    stationCode: string
    labelType: string
    primaryPrinterCode: string
}

export interface PrinterDevice {
    id?: string
    printerCode: string
    deviceName: string
    connectionProtocol: string
    supportedLanguage: string
    operationalStatus: string
    totalJobsPrinted?: number
}

export interface PrintSpoolJob {
    id?: string
    jobNumber: string
    labelType: string
    orderNumber?: string
    sourceStationCode?: string
    assignedPrinterCode: string
    dispatchProtocol: string
    formatLanguage: string
    copies: number
    status: string
    queuedAt?: string
    completedAt?: string
}

export interface GenerateLoadMbolRequest {
    loadNumber?: string
    waveNumber?: string
    orderNumbers: string[]
    stagingLaneCode?: string
    dockDoorCode?: string
    carrierCode?: string
    vehicleNumber?: string
    driverName?: string
    sealNumber?: string
}

export interface ShipConfirmRequest {
    vehicleNumber?: string
    driverName?: string
    sealNumber?: string
    shippedLines: Array<{
        locationCode: string
        lpn: string
        skuCode: string
        lotNumber?: string
        quantity: number
    }>
}

export interface OutboundLoadRecord {
    loadNumber: string
    mbolNumber: string
    shipReferenceUnit: string
    waveNumber?: string
    orderNumbers: string[]
    closedOrderNumbers?: string[]
    stagingLaneCode: string
    dockDoorCode: string
    carrierCode: string
    vehicleNumber?: string
    driverName?: string
    sealNumber?: string
    status: string
    inventoryDeductedLineCount?: number
}

export interface CreatePoRequest {
    poNumber: string
    supplierCode: string
    ownerCustomerCode: string
    lines: Array<{ lineNumber: number; skuCode: string; uom: string; orderedQty: number }>
}

export interface AcceptPoRequest {
    approvedBy: string
}

export interface ConvertPoToAsnRequest {
    asnNumber: string
    autoValidateAfterConversion?: boolean
    lineOverrides?: Array<{
        skuCode: string
        shippedQty: number
        lottables?: Record<string, string | number>
    }>
}

export interface InboundReceiptDetailLine {
    lineNumber: number
    skuCode: string
    uom: string
    expectedQty: number
    receivedGoodQty: number
    receivedDamagedQty: number
    lpn: string
    locationCode: string
    lotNumber: string
    expiryDate?: string
    dispositionStatus: string
    lotxlocxid?: string
    lineStatus: string
    lottables?: Record<string, string | number>
}

export interface InboundReceiptRecord {
    receiptNumber: string
    asnNumber: string
    poNumber?: string
    ownerCustomerCode: string
    dockLocationCode: string
    status: string
    lotxlocxidsCreated?: string[]
    details: InboundReceiptDetailLine[]
}

export interface ReceiveGrnFromAsnRequest {
    asnNumber: string
    receivingDockLocation: string
    receivedByOperatorId?: string
    lines: Array<{
        skuCode: string
        goodQty: number
        lpn: string
        itemType?: string
        unitWeightKg?: number
        unitVolumeCbm?: number
    }>
}

export interface ToastMessage {
    id: string
    type: 'success' | 'error' | 'info'
    text: string
}

// ── Warehouse AI Copilot Types ──────────────────────────────────
export interface CopilotChatTurn {
    role: 'user' | 'assistant'
    content: string
}

export interface CopilotChatRequest {
    sessionId?: string
    message: string
    history?: CopilotChatTurn[]
}

export interface CopilotActionProposal {
    proposalId: string
    actionType: string
    title: string
    description: string
    riskLevel: string
    parameters: Record<string, unknown>
}

export interface CopilotChatResponse {
    sessionId: string
    reply: string
    reasoningMode: string
    toolsInvoked: string[]
    proposedActions: CopilotActionProposal[]
    structuredSnapshot?: Record<string, unknown>
    respondedAt?: string
}

export interface CopilotExecuteActionRequest {
    actionType: string
    approvedByOperatorId?: string
    parameters: Record<string, unknown>
}