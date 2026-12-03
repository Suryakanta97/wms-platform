import { useEffect, useState } from 'react'
import {
  getWmsContext,
  inboundApi,
  inventoryApi,
  orderApi,
  pickingApi,
  putawayApi,
  shippingApi,
  waveApi,
  type InboundReceiptRecord,
  type InventoryBalance,
  type OrderValidationResponse,
  type OutboundLoadRecord,
  type PickSlipDocument,
  type PrintSpoolJob,
  type StorerWaveAllocationPolicy,
  type SuggestedLocationResponse,
  type ToastMessage,
  type WaveBuildExecutionRecord,
} from '../api/gateway'

import { WarehouseCopilotDrawer } from './WarehouseCopilotDrawer'

type TowerSection = 'waves' | 'inbound' | 'putaway' | 'pickslips' | 'dispatch' | 'inventory'

export function SupervisorControlTower() {
  const [section, setSection] = useState<TowerSection>('waves')
  const [loading, setLoading] = useState(false)
  const [copilotOpen, setCopilotOpen] = useState(false)
  const [toasts, setToasts] = useState<ToastMessage[]>([])
  const [ctx, setCtx] = useState(getWmsContext())

  // Live Operational Data
  const [policies, setPolicies] = useState<StorerWaveAllocationPolicy[]>([])
  const [waves, setWaves] = useState<WaveBuildExecutionRecord[]>([])
  const [pickSlips, setPickSlips] = useState<PickSlipDocument[]>([])
  const [printJobs, setPrintJobs] = useState<PrintSpoolJob[]>([])
  const [balances, setBalances] = useState<InventoryBalance[]>([])

  // Modal state for Printable Pick Slip & 15-Lottable Inspector
  const [modalSlip, setModalSlip] = useState<PickSlipDocument | null>(null)
  const [modalBalance, setModalBalance] = useState<InventoryBalance | null>(null)

  // --- Section 1: Storer/SKU Policy, Order Validation & Wave Build/Release ---
  const [policyStorer, setPolicyStorer] = useState(ctx.tenantId)
  const [policySku, setPolicySku] = useState('*')
  const [skuOverrideEnabled, setSkuOverrideEnabled] = useState(true)
  const [allocMode, setAllocMode] = useState<'AUTOMATED' | 'MANUAL'>('AUTOMATED')
  const [allocStrategy, setAllocStrategy] = useState('FEFO')
  const [reqLot07, setReqLot07] = useState('GRADE_A')
  const [loadBeforePick, setLoadBeforePick] = useState(false)
  const [requireSort, setRequireSort] = useState(false)

  const [orderNumber, setOrderNumber] = useState('SO-2026-1001')
  const [orderSku, setOrderSku] = useState('FAB-SJ-180GSM-GRG')
  const [orderQty, setOrderQty] = useState(4)
  const [validatedOrder, setValidatedOrder] = useState<OrderValidationResponse | null>(null)

  const [waveStorer, setWaveStorer] = useState(ctx.tenantId)
  const [waveSku, setWaveSku] = useState('FAB-SJ-180GSM-GRG')
  const [waveLocation, setWaveLocation] = useState('Z-BULK')

  // --- Section 2: Inbound PO -> ASN -> Editable Receipt -> Finalize to LOTLOCID ---
  const [poNumber, setPoNumber] = useState('PO-2026-0001')
  const [asnNumber, setAsnNumber] = useState('ASN-2026-9001')
  const [inbSku, setInbSku] = useState('FAB-SJ-180GSM-GRG')
  const [inbQty, setInbQty] = useState(10)
  const [inbLpn, setInbLpn] = useState('LPN-ROLL-2026-01')
  const [lot01, setLot01] = useState('LOT-2026-A1')
  const [lot02, setLot02] = useState('MILL-TIRUPUR-09')
  const [lot03, setLot03] = useState('IN')
  const [lot05, setLot05] = useState('2027-11-25')
  const [lot07, setLot07] = useState('GRADE_A')
  const [lot09, setLot09] = useState('CLEARED')
  const [lot14, setLot14] = useState(180)
  const [activeReceipt, setActiveReceipt] = useState<InboundReceiptRecord | null>(null)
  const [editGoodQty, setEditGoodQty] = useState<number>(10)
  const [editDamagedQty, setEditDamagedQty] = useState<number>(0)

  // --- Section 3: Suggested Location Engine ---
  const [sugSku, setSugSku] = useState('FAB-SJ-180GSM-GRG')
  const [sugItemType, setSugItemType] = useState('TEXTILE_ROLL')
  const [sugPkgSize, setSugPkgSize] = useState('LARGE_CARTON')
  const [sugQty, setSugQty] = useState(10)
  const [sugWeight, setSugWeight] = useState(18.5)
  const [sugVolume, setSugVolume] = useState(0.08)
  const [suggestionResult, setSuggestionResult] = useState<SuggestedLocationResponse | null>(null)

  // --- Section 4: Pick Slip & Module 30 Printer ---
  const [slipWaveNo, setSlipWaveNo] = useState('')
  const [slipPickerId, setSlipPickerId] = useState('OP_PICK_01')
  const [printerCode, setPrinterCode] = useState('PRINTER-PICK-01')

  // --- Section 5: Load, MBOL, Ship Reference Unit & Ship Confirmation ---
  const [loadWaveNo, setLoadWaveNo] = useState('')
  const [loadOrderNos, setLoadOrderNos] = useState('SO-2026-1001')
  const [dockDoor, setDockDoor] = useState('DOOR-OUT-01')
  const [carrierCode, setCarrierCode] = useState('MAERSK_LINE_LTL')
  const [vehicleNo, setVehicleNo] = useState('KA-01-MH-8821')
  const [driverName, setDriverName] = useState('Ramesh Gowda')
  const [sealNo, setSealNo] = useState('SEAL-99401')
  const [activeLoad, setActiveLoad] = useState<OutboundLoadRecord | null>(null)
  const [shipLoc, setShipLoc] = useState('Z-BULK-A02-B1')
  const [shipLpn, setShipLpn] = useState('LPN-ROLL-2026-01')
  const [shipSku, setShipSku] = useState('FAB-SJ-180GSM-GRG')
  const [shipLot, setShipLot] = useState('LOT-2026-A1')
  const [shipQty, setShipQty] = useState(4)

  // --- Section 6: Inventory Search ---
  const [invSearchSku, setInvSearchSku] = useState('')

  function addToast(type: ToastMessage['type'], text: string) {
    const id = Math.random().toString(36).slice(2)
    setToasts((prev) => [...prev, { id, type, text }])
    setTimeout(() => setToasts((prev) => prev.filter((t) => t.id !== id)), 4500)
  }

  async function refreshAll() {
    setLoading(true)
    try {
      const [pols, wvs, slips, jobs, bals] = await Promise.all([
        waveApi.listPolicies().catch(() => []),
        waveApi.listWaves().catch(() => []),
        pickingApi.listPickSlips().catch(() => []),
        shippingApi.listJobs().catch(() => []),
        inventoryApi.balances(invSearchSku ? { skuCode: invSearchSku } : undefined).catch(() => []),
      ])
      setPolicies(Array.isArray(pols) ? pols : [])
      setWaves(Array.isArray(wvs) ? wvs : [])
      setPickSlips(Array.isArray(slips) ? slips : [])
      setPrintJobs(Array.isArray(jobs) ? jobs : [])
      setBalances(Array.isArray(bals) ? bals : [])
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    refreshAll()
    const onCtxChange = () => {
      const next = getWmsContext()
      setCtx(next)
      setPolicyStorer(next.tenantId)
      setWaveStorer(next.tenantId)
      refreshAll()
    }
    window.addEventListener('wms-context-changed', onCtxChange)
    return () => window.removeEventListener('wms-context-changed', onCtxChange)
  }, [])

  // --- Section 1 Handlers ---
  async function handleSavePolicy(e: React.FormEvent) {
    e.preventDefault()
    setLoading(true)
    try {
      await waveApi.upsertPolicy({
        ownerCustomerCode: policyStorer,
        skuCode: policySku,
        skuLevelRuleOverrideEnabled: skuOverrideEnabled,
        allocationMode: allocMode,
        allocationStrategy: allocStrategy,
        mandatoryLottables: ['lottable01', 'lottable07'],
        requiredLottableValues: reqLot07.trim() ? { lottable07: reqLot07.trim() } : {},
        strictLottableOrderMatch: true,
        generateLoadBeforePicking: loadBeforePick,
        requireOrderSorting: requireSort,
        autoReleaseToPickingAfterAllocation: true,
        autoGeneratePickSlip: true,
      })
      addToast('success', `Policy saved for ${policyStorer} (SKU=${policySku}) in ${allocMode} mode`)
      await refreshAll()
    } catch (err: any) {
      addToast('error', err.message)
    } finally {
      setLoading(false)
    }
  }

  async function handleCreateAndValidateOrder(e: React.FormEvent) {
    e.preventDefault()
    setLoading(true)
    try {
      await orderApi
          .createOrder({
            orderNumber,
            ownerCustomerCode: waveStorer,
            customerCode: waveStorer,
            lines: [{ lineNumber: 1, skuCode: orderSku, uom: 'ROLL', orderedQty: Number(orderQty) }],
          })
          .catch(() => null)

      const valRes = await orderApi.validateOrder(orderNumber)
      setValidatedOrder(valRes)
      if (valRes.status === 'VALIDATED') {
        addToast('success', `Order ${orderNumber} passed Order Validation (VALIDATED)`)
      } else {
        addToast('error', `Order ${orderNumber} rejected: ${(valRes.validationErrors ?? []).join(', ')}`)
      }
    } catch (err: any) {
      addToast('error', err.message)
    } finally {
      setLoading(false)
    }
  }

  async function handleResubmitOrder() {
    setLoading(true)
    try {
      const fixedQty = Number(orderQty) > 0 ? Number(orderQty) : 1
      setOrderQty(fixedQty)
      const valRes = await orderApi.resubmitOrder(orderNumber, {
        ownerCustomerCode: waveStorer,
        creditHold: false,
        adminHold: false,
        lines: [{ lineNumber: 1, skuCode: orderSku, uom: 'ROLL', orderedQty: fixedQty }],
      })
      setValidatedOrder(valRes)
      if (valRes.status === 'VALIDATED') {
        addToast('success', `Order ${orderNumber} corrected, resubmitted & VALIDATED`)
      } else {
        addToast('error', `Order ${orderNumber} still rejected: ${(valRes.validationErrors ?? []).join(', ')}`)
      }
    } catch (err: any) {
      addToast('error', err.message)
    } finally {
      setLoading(false)
    }
  }

  async function handleCreateAndBuildWave(e: React.FormEvent) {
    e.preventDefault()
    setLoading(true)
    try {
      const built = await waveApi.createWave({
        ownerCustomerCode: waveStorer,
        skuCode: waveSku,
        locationCode: waveLocation,
        autoBuildImmediately: true,
        operatorId: 'WAVE_PLANNER_01',
      })
      addToast('success', `Wave ${built.waveNumber} built -> Status: ${built.status}`)
      await refreshAll()
    } catch (err: any) {
      addToast('error', err.message)
    } finally {
      setLoading(false)
    }
  }

  async function handleWaveAction(waveNumber: string, action: 'allocate' | 'unallocate' | 'release') {
    setLoading(true)
    try {
      if (action === 'allocate') {
        const res = await waveApi.allocateWave(waveNumber, 'WAVE_PLANNER_01')
        addToast('success', `Wave ${res.waveNumber} allocated (${res.totalAllocatedUnits} units)`)
      } else if (action === 'unallocate') {
        const res = await waveApi.unallocateWave(waveNumber, 'WAVE_PLANNER_01')
        addToast('info', `Wave ${res.waveNumber} unallocated; reserved stock released`)
      } else {
        const res = await waveApi.releaseWave(waveNumber, 'WAVE_PLANNER_01')
        addToast('success', `Wave ${res.waveNumber} released (WAVE_RELEASED) & Pickslip generated`)
      }
      await refreshAll()
    } catch (err: any) {
      addToast('error', err.message)
    } finally {
      setLoading(false)
    }
  }

  // --- Section 2 Handlers: PO -> ASN -> Editable Receipt -> Finalize to LOTLOCID ---
  async function handleCreateReceiptDraft() {
    setLoading(true)
    try {
      await inboundApi
          .createPo({
            poNumber,
            supplierCode: 'SUP_MILL_TIRUPUR',
            ownerCustomerCode: ctx.tenantId,
            lines: [{ lineNumber: 1, skuCode: inbSku, uom: 'ROLL', orderedQty: Number(inbQty) }],
          })
          .catch(() => null)

      await inboundApi.acceptPo(poNumber, { approvedBy: 'SUP_INB_01' })

      await inboundApi.convertPoToAsn(poNumber, {
        asnNumber,
        autoValidateAfterConversion: true,
        lineOverrides: [
          {
            skuCode: inbSku,
            shippedQty: Number(inbQty),
            lottables: {
              lottable01: lot01,
              lottable02: lot02,
              lottable03: lot03,
              lottable04: '2026-11-20',
              lottable05: lot05,
              lottable07: lot07,
              lottable09: lot09,
              lottable10: 'TEXTILE_ROLL',
              lottable14: Number(lot14),
            },
          },
        ],
      })

      const rcp = await inboundApi.createReceiptFromAsn(asnNumber, {
        dockLocationCode: 'DOCK-IN-01',
        operatorId: 'OP_RCV_01',
      })
      setActiveReceipt(rcp)
      if (rcp.details?.[0]) {
        setEditGoodQty(rcp.details[0].receivedGoodQty)
        setEditDamagedQty(rcp.details[0].receivedDamagedQty)
      }
      addToast('success', `Receipt ${rcp.receiptNumber} created & acknowledged (editable before Finalize)`)
    } catch (err: any) {
      addToast('error', err.message)
    } finally {
      setLoading(false)
    }
  }

  async function handleSaveReceiptLineEdit() {
    if (!activeReceipt) return
    setLoading(true)
    try {
      const updatedLine = await inboundApi.editReceiptLine(activeReceipt.receiptNumber, 1, {
        receivedGoodQty: Number(editGoodQty),
        receivedDamagedQty: Number(editDamagedQty),
        lpn: inbLpn,
      })
      setActiveReceipt({
        ...activeReceipt,
        details: activeReceipt.details.map((d) => (d.lineNumber === 1 ? updatedLine : d)),
      })
      addToast('success', `Updated Receipt ${activeReceipt.receiptNumber} line 1 qty/LPN`)
    } catch (err: any) {
      addToast('error', err.message)
    } finally {
      setLoading(false)
    }
  }

  async function handleFinalizeReceiptToLotLocId() {
    if (!activeReceipt) return
    setLoading(true)
    try {
      const finalized = await inboundApi.finalizeReceipt(activeReceipt.receiptNumber, 'OP_RCV_SUP')
      setActiveReceipt(finalized)
      addToast(
          'success',
          `Receipt ${finalized.receiptNumber} FINALIZED to LOTLOCID (${(finalized.lotxlocxidsCreated ?? []).join(', ')})`
      )
      await refreshAll()
    } catch (err: any) {
      addToast('error', err.message)
    } finally {
      setLoading(false)
    }
  }

  // --- Section 3 Handlers ---
  async function handleRecommendLocation(e: React.FormEvent) {
    e.preventDefault()
    setLoading(true)
    try {
      const res = await putawayApi.suggestLocation({
        skuCode: sugSku,
        itemType: sugItemType,
        packageSizeClass: sugPkgSize,
        quantity: Number(sugQty),
        unitWeightKg: Number(sugWeight),
        unitVolumeCbm: Number(sugVolume),
      })
      setSuggestionResult(res)
      addToast('success', `Suggested Location: ${res.primaryRecommendedLocation.locationCode}`)
    } catch (err: any) {
      addToast('error', err.message)
    } finally {
      setLoading(false)
    }
  }

  // --- Section 4 Handlers ---
  async function handleRegisterPickPrinter() {
    setLoading(true)
    try {
      await shippingApi.registerPrinter({
        printerCode,
        deviceName: 'Outbound Pick Desk Slip Printer',
        connectionProtocol: 'SIMULATED_VIRTUAL',
        supportedLanguage: 'RAW_TEXT',
        zoneCode: 'AMBIENT_PICK',
      })
      await shippingApi.routePrinter({
        stationCode: 'PICK-DESK-01',
        labelType: 'PICK_SLIP',
        primaryPrinterCode: printerCode,
      })
      addToast('success', `Registered printer ${printerCode} & routed PICK-DESK-01`)
      await refreshAll()
    } catch (err: any) {
      addToast('error', err.message)
    } finally {
      setLoading(false)
    }
  }

  async function handleGeneratePickSlip() {
    setLoading(true)
    try {
      const slip = await pickingApi.generatePickSlip({
        waveNumber: slipWaveNo.trim() || undefined,
        assignedPickerId: slipPickerId,
        printWorkstationId: 'PICK-DESK-01',
        autoSpoolToPrinter: true,
      })
      setModalSlip(slip)
      addToast('success', `Pick Slip ${slip.pickSlipNumber} generated (${slip.printSpoolStatus})`)
      await refreshAll()
    } catch (err: any) {
      addToast('error', err.message)
    } finally {
      setLoading(false)
    }
  }

  // --- Section 5 Handlers: Load, MBOL, Ship Reference Unit & Ship Confirm ---
  async function handleGenerateLoadMbol(e: React.FormEvent) {
    e.preventDefault()
    setLoading(true)
    try {
      const orders = loadOrderNos
          .split(',')
          .map((s) => s.trim())
          .filter(Boolean)
      const load = await shippingApi.generateLoadAndMbol({
        waveNumber: loadWaveNo.trim() || undefined,
        orderNumbers: orders,
        dockDoorCode: dockDoor,
        carrierCode,
        vehicleNumber: vehicleNo,
        driverName,
        sealNumber: sealNo,
      })
      setActiveLoad(load)
      addToast('success', `Generated Load ${load.loadNumber}, MBOL ${load.mbolNumber}, SRU ${load.shipReferenceUnit}`)
    } catch (err: any) {
      addToast('error', err.message)
    } finally {
      setLoading(false)
    }
  }

  async function handleShipConfirm() {
    if (!activeLoad) return
    setLoading(true)
    try {
      const confirmed = await shippingApi.confirmShipment(activeLoad.loadNumber, {
        vehicleNumber: vehicleNo,
        driverName,
        sealNumber: sealNo,
        shippedLines: [
          {
            locationCode: shipLoc,
            lpn: shipLpn,
            skuCode: shipSku,
            lotNumber: shipLot,
            quantity: Number(shipQty),
          },
        ],
      })
      setActiveLoad(confirmed)
      addToast('success', `Load ${confirmed.loadNumber} SHIPPED_AND_CLOSED; reserved inventory deducted`)
      await refreshAll()
    } catch (err: any) {
      addToast('error', err.message)
    } finally {
      setLoading(false)
    }
  }

  const totalAvailableUnits = balances.reduce((sum, b) => sum + (b.availableQty || 0), 0)
  const releasedWaveCount = waves.filter(
      (w) => w.status === 'WAVE_RELEASED' || w.status === 'ALLOCATED_AND_RELEASED_TO_PICKING'
  ).length

  return (
      <div>
        {/* Toast Notifications */}
        <div className="toast-container">
          {toasts.map((t) => (
              <div key={t.id} className={`toast ${t.type}`}>
                <span>{t.type === 'success' ? '✓' : t.type === 'error' ? '✗' : 'ℹ'}</span>
                <span>{t.text}</span>
              </div>
          ))}
        </div>

        {/* Header, AI Copilot & Refresh */}
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 18 }}>
          <div>
            <h1 className="section-title" style={{ marginBottom: 2 }}>Supervisor Control Tower</h1>
            <div style={{ fontSize: 12, color: 'var(--text-muted)' }}>
              Facility: <strong>{ctx.warehouseId}</strong> · Storer / Tenant: <strong>{ctx.tenantId}</strong>
            </div>
          </div>
          <div style={{ display: 'flex', gap: 8 }}>
            <button className="btn btn-primary" onClick={() => setCopilotOpen((v) => !v)}>
              ✨ AI Copilot
            </button>
            <button className="btn btn-outline" onClick={refreshAll} disabled={loading}>
              {loading ? 'Syncing…' : '↻ Refresh Live State'}
            </button>
          </div>
        </div>

        {/* KPI Tiles */}
        <div className="kpi-grid">
          <div className="kpi-tile purple">
            <div className="kpi-label">Scoped Waves</div>
            <div className="kpi-value">{waves.length}</div>
            <div className="kpi-sub">{releasedWaveCount} allocated / released</div>
          </div>
          <div className="kpi-tile blue">
            <div className="kpi-label">Storer / SKU Rules</div>
            <div className="kpi-value">{policies.length}</div>
            <div className="kpi-sub">
              {policies.filter((p) => p.allocationMode === 'AUTOMATED').length} automated policies
            </div>
          </div>
          <div className="kpi-tile green">
            <div className="kpi-label">Available Stock</div>
            <div className="kpi-value">{totalAvailableUnits.toFixed(1)}</div>
            <div className="kpi-sub">Across {balances.length} LOTLOCID rows</div>
          </div>
          <div className="kpi-tile amber">
            <div className="kpi-label">Pick Slips & Spool</div>
            <div className="kpi-value">{pickSlips.length}</div>
            <div className="kpi-sub">{printJobs.length} Module 30 print jobs</div>
          </div>
        </div>

        {/* Section Navigation */}
        <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', marginBottom: 20 }}>
          {(
              [
                { id: 'waves', label: '1. Order Validation & Wave Release' },
                { id: 'inbound', label: '2. PO → ASN → Receipt → Finalize (LOTLOCID)' },
                { id: 'putaway', label: '3. Suggested Location Engine' },
                { id: 'pickslips', label: '4. Pick Slips & Module 30 Spooler' },
                { id: 'dispatch', label: '5. Load, MBOL, Ship Ref & Ship Confirm' },
                { id: 'inventory', label: '6. Live LOTLOCID & 15-Lottable Stock' },
              ] as const
          ).map((tab) => (
              <button
                  key={tab.id}
                  className={`btn ${section === tab.id ? 'btn-primary' : 'btn-outline'}`}
                  onClick={() => setSection(tab.id)}
              >
                {tab.label}
              </button>
          ))}
        </div>

        {/* ═══════════════════════════════════════════════════════════════ */}
        {/* TAB 1: ORDER VALIDATION, WAVE BUILD, UNALLOCATE & WAVE RELEASE  */}
        {/* ═══════════════════════════════════════════════════════════════ */}
        {section === 'waves' && (
            <div className="grid-2">
              <div style={{ display: 'flex', flexDirection: 'column', gap: 20 }}>
                {/* Storer & SKU Policy Form */}
                <div className="card">
                  <div className="card-header">
                    <span className="card-title">Storer & Conditional SKU Rule Policy</span>
                    <span className="badge badge-purple">{allocMode}</span>
                  </div>
                  <form onSubmit={handleSavePolicy}>
                    <div className="form-row">
                      <div className="form-group">
                        <label className="form-label">Storer (Customer)</label>
                        <input
                            className="form-input"
                            value={policyStorer}
                            onChange={(e) => setPolicyStorer(e.target.value)}
                            required
                        />
                      </div>
                      <div className="form-group">
                        <label className="form-label">SKU Scope (* = Storer Default)</label>
                        <input
                            className="form-input"
                            value={policySku}
                            onChange={(e) => setPolicySku(e.target.value)}
                        />
                      </div>
                    </div>

                    <div className="form-row">
                      <div className="form-group">
                        <label className="form-label">Allocation Mode</label>
                        <select
                            className="form-select"
                            value={allocMode}
                            onChange={(e) => setAllocMode(e.target.value as 'AUTOMATED' | 'MANUAL')}
                        >
                          <option value="AUTOMATED">AUTOMATED (Immediate after Build)</option>
                          <option value="MANUAL">MANUAL (Pause for Planner Sign-off)</option>
                        </select>
                      </div>
                      <div className="form-group">
                        <label className="form-label">Allocation Strategy</label>
                        <select
                            className="form-select"
                            value={allocStrategy}
                            onChange={(e) => setAllocStrategy(e.target.value)}
                        >
                          <option value="FEFO">FEFO (First Expiry, First Out)</option>
                          <option value="FIFO">FIFO (First In, First Out)</option>
                          <option value="LIFO">LIFO (Last In, First Out)</option>
                        </select>
                      </div>
                    </div>

                    <div className="form-row">
                      <div className="form-group">
                        <label className="form-label">Required Lottable07 (Grade)</label>
                        <input
                            className="form-input"
                            value={reqLot07}
                            onChange={(e) => setReqLot07(e.target.value)}
                            placeholder="GRADE_A"
                        />
                      </div>
                      <div className="form-group" style={{ display: 'flex', flexDirection: 'column', gap: 6, justifyContent: 'center' }}>
                        <label style={{ display: 'flex', alignItems: 'center', gap: 6, fontSize: 12, cursor: 'pointer' }}>
                          <input
                              type="checkbox"
                              checked={skuOverrideEnabled}
                              onChange={(e) => setSkuOverrideEnabled(e.target.checked)}
                          />
                          SKU-Level Rule Overrides
                        </label>
                        <label style={{ display: 'flex', alignItems: 'center', gap: 6, fontSize: 12, cursor: 'pointer' }}>
                          <input
                              type="checkbox"
                              checked={loadBeforePick}
                              onChange={(e) => setLoadBeforePick(e.target.checked)}
                          />
                          Generate Load Plan Before Picking
                        </label>
                        <label style={{ display: 'flex', alignItems: 'center', gap: 6, fontSize: 12, cursor: 'pointer' }}>
                          <input
                              type="checkbox"
                              checked={requireSort}
                              onChange={(e) => setRequireSort(e.target.checked)}
                          />
                          Require Sorting / Consolidation (FN-805)
                        </label>
                      </div>
                    </div>

                    <button type="submit" className="btn btn-primary" style={{ width: '100%' }}>
                      Save Storer / SKU Policy
                    </button>
                  </form>
                </div>

                {/* Order Validation + Scoped Wave Build */}
                <div className="card">
                  <div className="card-header">
                    <span className="card-title">Phase 1 & 2: Order Validation → Scoped Wave Build</span>
                  </div>

                  <form onSubmit={handleCreateAndValidateOrder} style={{ marginBottom: 16, paddingBottom: 16, borderBottom: '1px solid var(--border)' }}>
                    <div className="subsection-title">Step 1 & 2: Create SO & Validate (Customer, SKU, Qty, Holds)</div>
                    <div className="form-row">
                      <div className="form-group">
                        <label className="form-label">Order #</label>
                        <input className="form-input" value={orderNumber} onChange={(e) => setOrderNumber(e.target.value)} />
                      </div>
                      <div className="form-group">
                        <label className="form-label">SKU & Ordered Qty</label>
                        <div style={{ display: 'flex', gap: 6 }}>
                          <input className="form-input" value={orderSku} onChange={(e) => setOrderSku(e.target.value)} />
                          <input
                              className="form-input"
                              type="number"
                              style={{ width: 76 }}
                              value={orderQty}
                              onChange={(e) => setOrderQty(Number(e.target.value))}
                          />
                        </div>
                      </div>
                    </div>
                    <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 8, flexWrap: 'wrap' }}>
                      <div style={{ display: 'flex', gap: 8 }}>
                        <button type="submit" className="btn btn-outline btn-sm" disabled={loading}>
                          ✓ Create & Validate Order
                        </button>
                        {validatedOrder?.status === 'VALIDATION_REJECTED' && (
                            <button
                                type="button"
                                className="btn btn-success btn-sm"
                                onClick={handleResubmitOrder}
                                disabled={loading}
                            >
                              ↻ Fix & Resubmit Order
                            </button>
                        )}
                      </div>
                      {validatedOrder && <StatusBadge status={validatedOrder.status} />}
                    </div>
                    {validatedOrder?.status === 'VALIDATION_REJECTED' &&
                        validatedOrder.validationErrors &&
                        validatedOrder.validationErrors.length > 0 && (
                            <div style={{ marginTop: 8, fontSize: 11, color: 'var(--danger)' }}>
                              Rejection reason: {validatedOrder.validationErrors.join(' · ')}
                            </div>
                        )}
                  </form>

                  <form onSubmit={handleCreateAndBuildWave}>
                    <div className="subsection-title">Step 3–5: Build Scoped Wave (SKU + Storer + Loc + Warehouse)</div>
                    <div className="form-row">
                      <div className="form-group">
                        <label className="form-label">Storer</label>
                        <input className="form-input" value={waveStorer} onChange={(e) => setWaveStorer(e.target.value)} required />
                      </div>
                      <div className="form-group">
                        <label className="form-label">SKU (* = All)</label>
                        <input className="form-input" value={waveSku} onChange={(e) => setWaveSku(e.target.value)} />
                      </div>
                    </div>
                    <div className="form-row">
                      <div className="form-group">
                        <label className="form-label">Location / Zone Prefix</label>
                        <input className="form-input" value={waveLocation} onChange={(e) => setWaveLocation(e.target.value)} />
                      </div>
                      <div className="form-group">
                        <label className="form-label">Warehouse (Facility)</label>
                        <input className="form-input" value={ctx.warehouseId} disabled />
                      </div>
                    </div>
                    <button type="submit" className="btn btn-primary" style={{ width: '100%' }}>
                      ▶ Build Wave & Evaluate Rules
                    </button>
                  </form>
                </div>
              </div>

              {/* Wave Build Results, Unallocate & Wave Release */}
              <div className="card">
                <div className="card-header">
                  <span className="card-title">Wave Build Executions, Unallocate & Wave Release</span>
                  <span style={{ fontSize: 12, color: 'var(--text-muted)' }}>{waves.length} waves</span>
                </div>

                {waves.length === 0 ? (
                    <div className="empty-state">No waves built yet for {ctx.warehouseId}.</div>
                ) : (
                    <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
                      {waves.map((wv) => {
                        const isBuilt = wv.status !== 'BUILD_FAILED'
                        const isAllocated =
                            wv.status === 'ALLOCATED_AND_RELEASED_TO_PICKING' || wv.status === 'WAVE_RELEASED'
                        const isReleased = wv.status === 'WAVE_RELEASED'
                        return (
                            <div
                                key={wv.waveNumber}
                                style={{
                                  background: 'var(--bg-primary)',
                                  border: '1px solid var(--border)',
                                  borderRadius: 'var(--radius-md)',
                                  padding: 16,
                                }}
                            >
                              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
                                <div>
                                  <strong style={{ color: 'var(--accent-light)', fontSize: 15 }}>{wv.waveNumber}</strong>
                                  <span style={{ marginLeft: 8, fontSize: 11, color: 'var(--text-muted)' }}>
                            {wv.appliedPolicyScope ?? 'STORER_DEFAULT'} · {wv.allocationMode}
                          </span>
                                </div>
                                <div style={{ display: 'flex', alignItems: 'center', gap: 6, flexWrap: 'wrap' }}>
                                  <StatusBadge status={wv.status} />
                                  {wv.status === 'BUILT_AWAITING_ALLOCATION' && (
                                      <button
                                          className="btn btn-success btn-sm"
                                          onClick={() => handleWaveAction(wv.waveNumber, 'allocate')}
                                      >
                                        ✓ Allocate
                                      </button>
                                  )}
                                  {isAllocated && (
                                      <>
                                        <button
                                            className="btn btn-danger btn-sm"
                                            onClick={() => handleWaveAction(wv.waveNumber, 'unallocate')}
                                        >
                                          Unallocate
                                        </button>
                                        <button
                                            className="btn btn-primary btn-sm"
                                            onClick={() => handleWaveAction(wv.waveNumber, 'release')}
                                        >
                                          Release Wave
                                        </button>
                                      </>
                                  )}
                                </div>
                              </div>

                              <div style={{ fontSize: 12, color: 'var(--text-secondary)', marginTop: 6 }}>
                                Storer: <strong>{wv.ownerCustomerCode}</strong> · SKU: <strong>{wv.filterSkuCode}</strong> · Loc:{' '}
                                <strong>{wv.filterLocationCode}</strong> · Allocated:{' '}
                                <strong style={{ color: 'var(--success)' }}>
                                  {wv.totalAllocatedUnits} / {wv.totalRequestedWaveUnits}
                                </strong>
                              </div>

                              {/* Wave Timeline */}
                              <div className="wave-timeline">
                                <div className="wave-step done">
                                  <div className="wave-dot">1</div>
                                  <div className="wave-label">Validated</div>
                                </div>
                                <div className={`wave-step ${isBuilt ? 'done' : 'active'}`}>
                                  <div className="wave-dot">2</div>
                                  <div className="wave-label">Built</div>
                                </div>
                                <div className={`wave-step ${isAllocated ? 'done' : isBuilt ? 'active' : ''}`}>
                                  <div className="wave-dot">3</div>
                                  <div className="wave-label">Allocated</div>
                                </div>
                                <div className={`wave-step ${isReleased ? 'done' : isAllocated ? 'active' : ''}`}>
                                  <div className="wave-dot">4</div>
                                  <div className="wave-label">Wave Released</div>
                                </div>
                              </div>

                              {/* Rule Audit List */}
                              <div style={{ display: 'flex', flexDirection: 'column', gap: 6, marginTop: 8 }}>
                                {(wv.waveBuildRuleResults ?? []).map((r) => (
                                    <div
                                        key={r.ruleCode}
                                        style={{
                                          display: 'flex',
                                          justifyContent: 'space-between',
                                          fontSize: 12,
                                          padding: '6px 10px',
                                          background: 'var(--bg-card)',
                                          borderRadius: 'var(--radius-sm)',
                                        }}
                                    >
                            <span>
                              <strong style={{ color: r.passed ? 'var(--success)' : 'var(--danger)' }}>
                                {r.passed ? '✓' : '✗'} {r.ruleCode}
                              </strong>
                              : {r.details}
                            </span>
                                    </div>
                                ))}
                              </div>
                            </div>
                        )
                      })}
                    </div>
                )}
              </div>
            </div>
        )}

        {/* ═══════════════════════════════════════════════════════════════ */}
        {/* TAB 2: PO -> ASN -> RECEIPT DETAIL -> EDIT -> FINALIZE LOTLOCID */}
        {/* ═══════════════════════════════════════════════════════════════ */}
        {section === 'inbound' && (
            <div className="grid-2">
              <div className="card">
                <div className="card-header">
                  <span className="card-title">Step A: PO → ASN (15 Lottables) → Create Receipt & Detail</span>
                </div>

                <div className="form-row">
                  <div className="form-group">
                    <label className="form-label">Purchase Order #</label>
                    <input className="form-input" value={poNumber} onChange={(e) => setPoNumber(e.target.value)} />
                  </div>
                  <div className="form-group">
                    <label className="form-label">ASN #</label>
                    <input className="form-input" value={asnNumber} onChange={(e) => setAsnNumber(e.target.value)} />
                  </div>
                </div>

                <div className="form-row">
                  <div className="form-group">
                    <label className="form-label">SKU Code</label>
                    <input className="form-input" value={inbSku} onChange={(e) => setInbSku(e.target.value)} />
                  </div>
                  <div className="form-group">
                    <label className="form-label">Expected Qty & LPN</label>
                    <div style={{ display: 'flex', gap: 6 }}>
                      <input
                          className="form-input"
                          type="number"
                          style={{ width: 80 }}
                          value={inbQty}
                          onChange={(e) => setInbQty(Number(e.target.value))}
                      />
                      <input className="form-input" value={inbLpn} onChange={(e) => setInbLpn(e.target.value)} />
                    </div>
                  </div>
                </div>

                <div className="subsection-title" style={{ marginTop: 12 }}>15-Lottable Attributes (Lottable01 – Lottable15)</div>
                <div className="form-row">
                  <div className="form-group">
                    <label className="form-label">Lottable01 (Batch / Lot)</label>
                    <input className="form-input" value={lot01} onChange={(e) => setLot01(e.target.value)} />
                  </div>
                  <div className="form-group">
                    <label className="form-label">Lottable02 (Mill / Dye Lot)</label>
                    <input className="form-input" value={lot02} onChange={(e) => setLot02(e.target.value)} />
                  </div>
                </div>
                <div className="form-row">
                  <div className="form-group">
                    <label className="form-label">Lottable03 (Origin) & Lottable05 (Expiry)</label>
                    <div style={{ display: 'flex', gap: 6 }}>
                      <input className="form-input" style={{ width: 70 }} value={lot03} onChange={(e) => setLot03(e.target.value)} />
                      <input className="form-input" value={lot05} onChange={(e) => setLot05(e.target.value)} />
                    </div>
                  </div>
                  <div className="form-group">
                    <label className="form-label">Lottable07 (Grade) & Lottable14 (GSM)</label>
                    <div style={{ display: 'flex', gap: 6 }}>
                      <input className="form-input" value={lot07} onChange={(e) => setLot07(e.target.value)} />
                      <input
                          className="form-input"
                          type="number"
                          style={{ width: 85 }}
                          value={lot14}
                          onChange={(e) => setLot14(Number(e.target.value))}
                      />
                    </div>
                  </div>
                </div>
                <div className="form-group">
                  <label className="form-label">Lottable09 (Customs / Bond Status)</label>
                  <input className="form-input" value={lot09} onChange={(e) => setLot09(e.target.value)} />
                </div>

                <button className="btn btn-primary" style={{ width: '100%' }} onClick={handleCreateReceiptDraft} disabled={loading}>
                  1. Convert PO → ASN & Create Editable Receipt
                </button>
              </div>

              <div className="card">
                <div className="card-header">
                  <span className="card-title">Step B: Edit Receipt Detail → Finalize to LOTLOCID</span>
                  {activeReceipt && <StatusBadge status={activeReceipt.status} />}
                </div>

                {!activeReceipt ? (
                    <div className="empty-state">
                      Create a Receipt from ASN on the left to acknowledge items, edit received quantities, and finalize into the LOTLOCID inventory table.
                    </div>
                ) : (
                    <div>
                      <div style={{ fontSize: 13, marginBottom: 12 }}>
                        Receipt: <strong style={{ color: 'var(--accent-light)' }}>{activeReceipt.receiptNumber}</strong> · ASN:{' '}
                        <strong>{activeReceipt.asnNumber}</strong> · Storer: <strong>{activeReceipt.ownerCustomerCode}</strong>
                      </div>

                      <table className="data-table" style={{ marginBottom: 14 }}>
                        <thead>
                        <tr>
                          <th>Line</th>
                          <th>SKU</th>
                          <th>LPN</th>
                          <th>Good Qty</th>
                          <th>Damaged</th>
                          <th>Status</th>
                        </tr>
                        </thead>
                        <tbody>
                        {(activeReceipt.details ?? []).map((line) => (
                            <tr key={line.lineNumber}>
                              <td>{line.lineNumber}</td>
                              <td><strong>{line.skuCode}</strong></td>
                              <td>{line.lpn}</td>
                              <td style={{ color: 'var(--success)', fontWeight: 700 }}>{line.receivedGoodQty}</td>
                              <td style={{ color: 'var(--danger)' }}>{line.receivedDamagedQty}</td>
                              <td><StatusBadge status={line.lineStatus} /></td>
                            </tr>
                        ))}
                        </tbody>
                      </table>

                      {activeReceipt.status !== 'COMPLETED' && (
                          <div
                              style={{
                                background: 'var(--bg-primary)',
                                padding: 14,
                                borderRadius: 'var(--radius-md)',
                                border: '1px solid var(--border)',
                                marginBottom: 14,
                              }}
                          >
                            <div className="subsection-title">Edit Line 1 Quantity / LPN Before Finalize</div>
                            <div className="form-row">
                              <div className="form-group">
                                <label className="form-label">Received Good Qty</label>
                                <input
                                    className="form-input"
                                    type="number"
                                    value={editGoodQty}
                                    onChange={(e) => setEditGoodQty(Number(e.target.value))}
                                />
                              </div>
                              <div className="form-group">
                                <label className="form-label">Received Damaged Qty</label>
                                <input
                                    className="form-input"
                                    type="number"
                                    value={editDamagedQty}
                                    onChange={(e) => setEditDamagedQty(Number(e.target.value))}
                                />
                              </div>
                            </div>
                            <button className="btn btn-outline btn-sm" onClick={handleSaveReceiptLineEdit} disabled={loading}>
                              Save Line Quantity Edit
                            </button>
                          </div>
                      )}

                      <button
                          className="btn btn-success"
                          style={{ width: '100%' }}
                          onClick={handleFinalizeReceiptToLotLocId}
                          disabled={loading || activeReceipt.status === 'COMPLETED'}
                      >
                        {activeReceipt.status === 'COMPLETED'
                            ? '✓ Finalized to LOTLOCID Inventory (COMPLETED)'
                            : '2. Finalize Receipt (Storer-Based) → Post to LOTLOCID Inventory'}
                      </button>

                      {activeReceipt.lotxlocxidsCreated && activeReceipt.lotxlocxidsCreated.length > 0 && (
                          <div style={{ marginTop: 12, fontSize: 12, color: 'var(--success)' }}>
                            Created LOTLOCID keys: <code>{activeReceipt.lotxlocxidsCreated.join(', ')}</code>
                          </div>
                      )}
                    </div>
                )}
              </div>
            </div>
        )}

        {/* ═══════════════════════════════════════════════════════════════ */}
        {/* TAB 3: SUGGESTED LOCATION ENGINE                                */}
        {/* ═══════════════════════════════════════════════════════════════ */}
        {section === 'putaway' && (
            <div className="grid-2">
              <div className="card">
                <div className="card-header">
                  <span className="card-title">Suggested Location Engine (Item Type & Bin Size)</span>
                </div>
                <form onSubmit={handleRecommendLocation}>
                  <div className="form-row">
                    <div className="form-group">
                      <label className="form-label">SKU Code</label>
                      <input className="form-input" value={sugSku} onChange={(e) => setSugSku(e.target.value)} required />
                    </div>
                    <div className="form-group">
                      <label className="form-label">Item Type</label>
                      <select className="form-select" value={sugItemType} onChange={(e) => setSugItemType(e.target.value)}>
                        <option value="TEXTILE_ROLL">TEXTILE_ROLL</option>
                        <option value="AMBIENT">AMBIENT</option>
                        <option value="COLD_CHAIN">COLD_CHAIN</option>
                        <option value="HAZMAT">HAZMAT</option>
                        <option value="FRAGILE">FRAGILE</option>
                        <option value="BULK">BULK</option>
                      </select>
                    </div>
                  </div>

                  <div className="form-row">
                    <div className="form-group">
                      <label className="form-label">Package Size Class</label>
                      <select className="form-select" value={sugPkgSize} onChange={(e) => setSugPkgSize(e.target.value)}>
                        <option value="SMALL_BIN">SMALL_BIN</option>
                        <option value="MEDIUM_TOTE">MEDIUM_TOTE</option>
                        <option value="LARGE_CARTON">LARGE_CARTON</option>
                        <option value="PALLET_LOAD">PALLET_LOAD</option>
                      </select>
                    </div>
                    <div className="form-group">
                      <label className="form-label">Incoming Quantity</label>
                      <input
                          className="form-input"
                          type="number"
                          value={sugQty}
                          onChange={(e) => setSugQty(Number(e.target.value))}
                      />
                    </div>
                  </div>

                  <div className="form-row">
                    <div className="form-group">
                      <label className="form-label">Unit Weight (kg)</label>
                      <input
                          className="form-input"
                          type="number"
                          step="0.1"
                          value={sugWeight}
                          onChange={(e) => setSugWeight(Number(e.target.value))}
                      />
                    </div>
                    <div className="form-group">
                      <label className="form-label">Unit Volume (cbm)</label>
                      <input
                          className="form-input"
                          type="number"
                          step="0.01"
                          value={sugVolume}
                          onChange={(e) => setSugVolume(Number(e.target.value))}
                      />
                    </div>
                  </div>

                  <button type="submit" className="btn btn-primary" style={{ width: '100%' }}>
                    Recommend Optimal Storage Location
                  </button>
                </form>
              </div>

              <div className="card">
                <div className="card-header">
                  <span className="card-title">Ranked Location Recommendations</span>
                </div>
                {!suggestionResult ? (
                    <div className="empty-state">Submit SKU dimensions and item type to compute ranked storage bins.</div>
                ) : (
                    <div>
                      <div
                          style={{
                            background: 'var(--bg-primary)',
                            border: '1px solid var(--success)',
                            borderRadius: 'var(--radius-md)',
                            padding: 16,
                            marginBottom: 14,
                          }}
                      >
                        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                          <span className="badge badge-green">PRIMARY TARGET</span>
                          <strong style={{ color: 'var(--success)' }}>
                            Score: {suggestionResult.primaryRecommendedLocation.matchScore} / 100
                          </strong>
                        </div>
                        <div style={{ fontSize: 22, fontWeight: 800, marginTop: 6, color: 'var(--text-primary)' }}>
                          {suggestionResult.primaryRecommendedLocation.locationCode}
                        </div>
                        <div style={{ fontSize: 12, color: 'var(--text-secondary)', marginTop: 4 }}>
                          Zone: <strong>{suggestionResult.primaryRecommendedLocation.zoneCode}</strong> · Tier:{' '}
                          <strong>{suggestionResult.primaryRecommendedLocation.ergonomicTier ?? 'STANDARD'}</strong>
                        </div>
                        <div style={{ fontSize: 12, color: 'var(--accent-light)', marginTop: 6 }}>
                          {suggestionResult.primaryRecommendedLocation.selectionReason}
                        </div>
                      </div>

                      {suggestionResult.alternativeLocations.length > 0 && (
                          <>
                            <div className="subsection-title">Alternative Ranked Locations</div>
                            <table className="data-table">
                              <thead>
                              <tr>
                                <th>Rank</th>
                                <th>Location</th>
                                <th>Zone</th>
                                <th>Score</th>
                              </tr>
                              </thead>
                              <tbody>
                              {suggestionResult.alternativeLocations.map((alt) => (
                                  <tr key={alt.locationCode}>
                                    <td>#{alt.rank}</td>
                                    <td><strong>{alt.locationCode}</strong></td>
                                    <td>{alt.zoneCode}</td>
                                    <td>{alt.matchScore}</td>
                                  </tr>
                              ))}
                              </tbody>
                            </table>
                          </>
                      )}
                    </div>
                )}
              </div>
            </div>
        )}

        {/* ═══════════════════════════════════════════════════════════════ */}
        {/* TAB 4: PICK SLIPS & MODULE 30 PRINTER SPOOLER                   */}
        {/* ═══════════════════════════════════════════════════════════════ */}
        {section === 'pickslips' && (
            <div className="grid-2">
              <div className="card">
                <div className="card-header">
                  <span className="card-title">Warehouse Pick Slips (Serpentine Walk Order)</span>
                  <button className="btn btn-primary btn-sm" onClick={handleGeneratePickSlip}>
                    + Generate & Auto-Spool Slip
                  </button>
                </div>

                <div className="form-row" style={{ marginBottom: 12 }}>
                  <div className="form-group">
                    <label className="form-label">Filter Wave # (Optional)</label>
                    <input
                        className="form-input"
                        value={slipWaveNo}
                        onChange={(e) => setSlipWaveNo(e.target.value)}
                        placeholder="All open pick tasks"
                    />
                  </div>
                  <div className="form-group">
                    <label className="form-label">Assign Picker ID</label>
                    <input className="form-input" value={slipPickerId} onChange={(e) => setSlipPickerId(e.target.value)} />
                  </div>
                </div>

                {pickSlips.length === 0 ? (
                    <div className="empty-state">No pick slips generated yet.</div>
                ) : (
                    <div className="pick-slips-list">
                      {pickSlips.map((slip) => (
                          <div key={slip.pickSlipNumber} className="pick-slip-item" onClick={() => setModalSlip(slip)}>
                            <div className="pick-slip-num">{slip.pickSlipNumber}</div>
                            <div style={{ flex: 1 }}>
                              <div style={{ fontSize: 13, fontWeight: 600 }}>
                                Picker: {slip.assignedPickerId || 'UNASSIGNED'} · {slip.totalPickLines} lines ({slip.totalUnitsToPick} units)
                              </div>
                              <div className="pick-slip-meta">
                                Printer: {slip.assignedPrinterCode || 'PICK-DESK-01'} · Job: {slip.printSpoolJobNumber || '—'}
                              </div>
                            </div>
                            <StatusBadge status={slip.printSpoolStatus || slip.status || 'GENERATED'} />
                          </div>
                      ))}
                    </div>
                )}
              </div>

              <div className="card">
                <div className="card-header">
                  <span className="card-title">Module 30 Hardware Printer Spooler</span>
                  <div style={{ display: 'flex', gap: 6 }}>
                    <input
                        className="form-input"
                        style={{ width: 145, padding: '4px 8px', fontSize: 12 }}
                        value={printerCode}
                        onChange={(e) => setPrinterCode(e.target.value)}
                    />
                    <button className="btn btn-outline btn-sm" onClick={handleRegisterPickPrinter}>
                      Register Desk Printer
                    </button>
                  </div>
                </div>

                {printJobs.length === 0 ? (
                    <div className="empty-state">No spool jobs in Module 30 queue yet.</div>
                ) : (
                    <table className="data-table">
                      <thead>
                      <tr>
                        <th>Job #</th>
                        <th>Type</th>
                        <th>Printer</th>
                        <th>Protocol</th>
                        <th>Status</th>
                      </tr>
                      </thead>
                      <tbody>
                      {printJobs.map((job) => (
                          <tr key={job.jobNumber}>
                            <td><strong>{job.jobNumber}</strong></td>
                            <td>{job.labelType}</td>
                            <td>{job.assignedPrinterCode}</td>
                            <td>{job.dispatchProtocol}</td>
                            <td><StatusBadge status={job.status} /></td>
                          </tr>
                      ))}
                      </tbody>
                    </table>
                )}
              </div>
            </div>
        )}

        {/* ═══════════════════════════════════════════════════════════════ */}
        {/* TAB 5: LOAD PLAN, MBOL, SHIP REF UNIT & SHIP CONFIRMATION       */}
        {/* ═══════════════════════════════════════════════════════════════ */}
        {section === 'dispatch' && (
            <div className="grid-2">
              <div className="card">
                <div className="card-header">
                  <span className="card-title">Phase 4: Generate Load Plan, MBOL & Ship Reference Unit</span>
                </div>
                <form onSubmit={handleGenerateLoadMbol}>
                  <div className="form-row">
                    <div className="form-group">
                      <label className="form-label">Order Numbers (comma-separated)</label>
                      <input className="form-input" value={loadOrderNos} onChange={(e) => setLoadOrderNos(e.target.value)} required />
                    </div>
                    <div className="form-group">
                      <label className="form-label">Wave # (Optional)</label>
                      <input className="form-input" value={loadWaveNo} onChange={(e) => setLoadWaveNo(e.target.value)} />
                    </div>
                  </div>
                  <div className="form-row">
                    <div className="form-group">
                      <label className="form-label">Outbound Dock Door</label>
                      <input className="form-input" value={dockDoor} onChange={(e) => setDockDoor(e.target.value)} />
                    </div>
                    <div className="form-group">
                      <label className="form-label">Carrier Code</label>
                      <input className="form-input" value={carrierCode} onChange={(e) => setCarrierCode(e.target.value)} />
                    </div>
                  </div>
                  <div className="form-row">
                    <div className="form-group">
                      <label className="form-label">Vehicle / Trailer #</label>
                      <input className="form-input" value={vehicleNo} onChange={(e) => setVehicleNo(e.target.value)} />
                    </div>
                    <div className="form-group">
                      <label className="form-label">Driver & Seal #</label>
                      <div style={{ display: 'flex', gap: 6 }}>
                        <input className="form-input" value={driverName} onChange={(e) => setDriverName(e.target.value)} />
                        <input className="form-input" style={{ width: 110 }} value={sealNo} onChange={(e) => setSealNo(e.target.value)} />
                      </div>
                    </div>
                  </div>
                  <button type="submit" className="btn btn-primary" style={{ width: '100%' }} disabled={loading}>
                    1. Generate Load, MBOL & Ship Reference Unit
                  </button>
                </form>
              </div>

              <div className="card">
                <div className="card-header">
                  <span className="card-title">Phase 5: Ship Confirmation & Reserved Inventory Deduction</span>
                  {activeLoad && <StatusBadge status={activeLoad.status} />}
                </div>

                {!activeLoad ? (
                    <div className="empty-state">
                      Generate a Load Plan + MBOL + Ship Reference Unit on the left to execute physical loading and Ship Confirmation.
                    </div>
                ) : (
                    <div>
                      <div className="result-row">
                        <span className="result-label">Load Number</span>
                        <span className="result-value" style={{ color: 'var(--accent-light)' }}>{activeLoad.loadNumber}</span>
                      </div>
                      <div className="result-row">
                        <span className="result-label">Master Bill of Lading (MBOL)</span>
                        <span className="result-value">{activeLoad.mbolNumber}</span>
                      </div>
                      <div className="result-row">
                        <span className="result-label">Ship Reference Unit (SRU)</span>
                        <span className="result-value">{activeLoad.shipReferenceUnit}</span>
                      </div>
                      <div className="result-row">
                        <span className="result-label">Door / Vehicle / Seal</span>
                        <span className="result-value">
                    {activeLoad.dockDoorCode} · {activeLoad.vehicleNumber || vehicleNo} · {activeLoad.sealNumber || sealNo}
                  </span>
                      </div>
                      {activeLoad.closedOrderNumbers && activeLoad.closedOrderNumbers.length > 0 && (
                          <div className="result-row">
                            <span className="result-label">Orders Closed</span>
                            <span className="result-value" style={{ color: 'var(--success)' }}>
                      {activeLoad.closedOrderNumbers.join(', ')}
                    </span>
                          </div>
                      )}

                      {activeLoad.status !== 'SHIPPED_AND_CLOSED' && (
                          <div
                              style={{
                                marginTop: 14,
                                padding: 12,
                                background: 'var(--bg-primary)',
                                borderRadius: 'var(--radius-md)',
                                border: '1px solid var(--border)',
                              }}
                          >
                            <div className="subsection-title">Reserved LOTLOCID Stock to Deduct at Ship Confirm</div>
                            <div className="form-row">
                              <div className="form-group">
                                <label className="form-label">Location & LPN</label>
                                <div style={{ display: 'flex', gap: 6 }}>
                                  <input className="form-input" value={shipLoc} onChange={(e) => setShipLoc(e.target.value)} />
                                  <input className="form-input" value={shipLpn} onChange={(e) => setShipLpn(e.target.value)} />
                                </div>
                              </div>
                              <div className="form-group">
                                <label className="form-label">SKU, Lot & Qty</label>
                                <div style={{ display: 'flex', gap: 6 }}>
                                  <input className="form-input" value={shipSku} onChange={(e) => setShipSku(e.target.value)} />
                                  <input className="form-input" style={{ width: 95 }} value={shipLot} onChange={(e) => setShipLot(e.target.value)} />
                                  <input className="form-input" type="number" style={{ width: 65 }} value={shipQty} onChange={(e) => setShipQty(Number(e.target.value))} />
                                </div>
                              </div>
                            </div>
                          </div>
                      )}

                      <button
                          className="btn btn-success"
                          style={{ width: '100%', marginTop: 14 }}
                          onClick={handleShipConfirm}
                          disabled={loading || activeLoad.status === 'SHIPPED_AND_CLOSED'}
                      >
                        {activeLoad.status === 'SHIPPED_AND_CLOSED'
                            ? '✓ Shipped, Inventory Deducted & Order Closed'
                            : '2. Confirm Shipment → Deduct Reserved Inventory → Close Order'}
                      </button>
                    </div>
                )}
              </div>
            </div>
        )}

        {/* ═══════════════════════════════════════════════════════════════ */}
        {/* TAB 6: LIVE LOTLOCID & 15-LOTTABLE INVENTORY                    */}
        {/* ═══════════════════════════════════════════════════════════════ */}
        {section === 'inventory' && (
            <div className="card">
              <div className="card-header">
                <span className="card-title">Live LOTLOCID Inventory & 15-Lottable Metadata</span>
                <div style={{ display: 'flex', gap: 8 }}>
                  <input
                      className="form-input"
                      style={{ width: 220, padding: '5px 10px', fontSize: 12 }}
                      placeholder="Filter by SKU Code..."
                      value={invSearchSku}
                      onChange={(e) => setInvSearchSku(e.target.value)}
                  />
                  <button className="btn btn-primary btn-sm" onClick={refreshAll}>
                    Search
                  </button>
                </div>
              </div>

              {balances.length === 0 ? (
                  <div className="empty-state">No inventory balances found in {ctx.warehouseId}.</div>
              ) : (
                  <div style={{ overflowX: 'auto' }}>
                    <table className="data-table">
                      <thead>
                      <tr>
                        <th>LOTLOCID (Lot | Loc | ID)</th>
                        <th>SKU</th>
                        <th>Storer</th>
                        <th>Avail / Res / OnHand</th>
                        <th>Status</th>
                        <th>15 Lottables</th>
                      </tr>
                      </thead>
                      <tbody>
                      {balances.map((b, idx) => (
                          <tr key={b.id || `${b.locationCode}-${b.lpn}-${idx}`}>
                            <td>
                              <strong style={{ color: 'var(--accent-light)' }}>
                                {b.lotxlocxid || `${b.lotNumber}|${b.locationCode}|${b.lpn}`}
                              </strong>
                            </td>
                            <td>{b.skuCode}</td>
                            <td>{b.ownerCustomerCode || ctx.tenantId}</td>
                            <td>
                              <strong style={{ color: 'var(--success)' }}>{b.availableQty}</strong> /{' '}
                              <span style={{ color: 'var(--info)' }}>{b.reservedQty}</span> / {b.onHandQty}
                            </td>
                            <td><StatusBadge status={b.stockStatus} /></td>
                            <td>
                              <button className="btn btn-outline btn-sm" onClick={() => setModalBalance(b)}>
                                Inspect 15 Lottables
                              </button>
                            </td>
                          </tr>
                      ))}
                      </tbody>
                    </table>
                  </div>
              )}
            </div>
        )}

        {/* Modal: Printable Pick Slip Handover Sheet */}
        {modalSlip && (
            <div className="modal-backdrop" onClick={() => setModalSlip(null)}>
              <div className="modal-content" style={{ maxWidth: 680 }} onClick={(e) => e.stopPropagation()}>
                <div className="card-header">
                  <span className="card-title">Pick Slip Handover Sheet — {modalSlip.pickSlipNumber}</span>
                  <button className="btn btn-outline btn-sm" onClick={() => setModalSlip(null)}>✕ Close</button>
                </div>
                <div className="print-preview">{modalSlip.printableHandoverSheet}</div>
                <div style={{ display: 'flex', gap: 10, marginTop: 16 }}>
                  <button
                      className="btn btn-success"
                      style={{ flex: 1 }}
                      onClick={async () => {
                        await pickingApi.handoverPickSlip(modalSlip.pickSlipNumber, slipPickerId)
                        addToast('success', `Pick Slip ${modalSlip.pickSlipNumber} handed over to ${slipPickerId}`)
                        setModalSlip(null)
                        refreshAll()
                      }}
                  >
                    ✓ Confirm Handover to Picker
                  </button>
                  <button
                      className="btn btn-primary"
                      style={{ flex: 1 }}
                      onClick={() => {
                        if (modalSlip.printableHandoverSheet) {
                          navigator.clipboard?.writeText(modalSlip.printableHandoverSheet)
                          addToast('info', 'Printable slip copied to clipboard')
                        }
                      }}
                  >
                    📋 Copy Handover Text
                  </button>
                </div>
              </div>
            </div>
        )}

        {/* Modal: 15-Lottable Attribute Grid */}
        {modalBalance && (
            <div className="modal-backdrop" onClick={() => setModalBalance(null)}>
              <div className="modal-content" style={{ maxWidth: 620 }} onClick={(e) => e.stopPropagation()}>
                <div className="card-header">
                  <span className="card-title">15-Lottable Attributes — {modalBalance.skuCode} ({modalBalance.lpn})</span>
                  <button className="btn btn-outline btn-sm" onClick={() => setModalBalance(null)}>✕ Close</button>
                </div>
                <div className="lottables-grid">
                  {Array.from({ length: 15 }, (_, i) => {
                    const key = `lottable${String(i + 1).padStart(2, '0')}`
                    const val =
                        modalBalance.lottables?.[key] ??
                        (key === 'lottable01' ? modalBalance.lotNumber : key === 'lottable05' ? modalBalance.expiryDate : '—')
                    return (
                        <div key={key} className="lottable-cell">
                          <div className="lottable-key">{key}</div>
                          <div className="lottable-val">{val !== undefined && val !== null && val !== '' ? String(val) : '—'}</div>
                        </div>
                    )
                  })}
                </div>
              </div>
            </div>
        )}

        {/* AI Copilot Drawer */}
        <WarehouseCopilotDrawer
            open={copilotOpen}
            onClose={() => setCopilotOpen(false)}
            onActionExecuted={() => {
              addToast('success', 'Copilot action executed — refreshing Control Tower')
              refreshAll()
            }}
        />
      </div>
  )
}

function StatusBadge({ status }: { status: string }) {
  const map: Record<string, string> = {
    AVAILABLE: 'green',
    SPOOLED: 'green',
    COMPLETED: 'green',
    ALLOCATED_AND_RELEASED_TO_PICKING: 'green',
    WAVE_RELEASED: 'green',
    SHIPPED_AND_CLOSED: 'green',
    ACCEPTED: 'green',
    VALIDATED: 'green',
    POSTED: 'green',
    POSTED_TO_LOTLOCID: 'green',
    OPEN_FOR_RECEIVING: 'amber',
    BUILT_AWAITING_ALLOCATION: 'amber',
    QUEUED_ASYNC_RETRY: 'amber',
    QC_HOLD: 'amber',
    PENDING: 'amber',
    GENERATED: 'blue',
    LOAD_AND_MBOL_GENERATED: 'blue',
    ALLOCATED: 'blue',
    IN_PROGRESS: 'blue',
    HANDED_TO_PICKER: 'purple',
    BUILD_FAILED: 'red',
    VALIDATION_REJECTED: 'red',
    BLOCKED: 'red',
    FAILED: 'red',
  }
  return <span className={`badge badge-${map[status] ?? 'gray'}`}>{status}</span>
}