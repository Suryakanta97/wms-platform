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
  type InventoryBalance,
  type PickSlipDocument,
  type PrintSpoolJob,
  type StorerWaveAllocationPolicy,
  type SuggestedLocationResponse,
  type ToastMessage,
  type WaveBuildExecutionRecord,
} from '../api/gateway'

import { WarehouseCopilotDrawer } from './WarehouseCopilotDrawer'

type TowerSection = 'waves' | 'inbound' | 'putaway' | 'pickslips' | 'inventory'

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

  // --- Section 1: Storer/SKU Policy & Wave Build ---
  const [policyStorer, setPolicyStorer] = useState(ctx.tenantId)
  const [policySku, setPolicySku] = useState('*')
  const [skuOverrideEnabled, setSkuOverrideEnabled] = useState(true)
  const [allocMode, setAllocMode] = useState<'AUTOMATED' | 'MANUAL'>('AUTOMATED')
  const [allocStrategy, setAllocStrategy] = useState('FEFO')
  const [reqLot07, setReqLot07] = useState('GRADE_A')

  const [orderNumber, setOrderNumber] = useState('SO-2026-1001')
  const [orderSku, setOrderSku] = useState('FAB-SJ-180GSM-GRG')
  const [orderQty, setOrderQty] = useState(4)

  const [waveStorer, setWaveStorer] = useState(ctx.tenantId)
  const [waveSku, setWaveSku] = useState('FAB-SJ-180GSM-GRG')
  const [waveLocation, setWaveLocation] = useState('Z-BULK')

  // --- Section 2: Inbound PO -> Accept -> ASN (15 Lottables) -> Validate -> GRN ---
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
  const [inboundLog, setInboundLog] = useState<Record<string, unknown> | null>(null)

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

  // --- Section 5: Inventory Search ---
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

  // --- Handlers ---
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

  async function handleCreateQuickOrder(e: React.FormEvent) {
    e.preventDefault()
    setLoading(true)
    try {
      await orderApi.createOrder({
        orderNumber,
        ownerCustomerCode: waveStorer,
        customerCode: waveStorer,
        lines: [{ lineNumber: 1, skuCode: orderSku, uom: 'ROLL', orderedQty: Number(orderQty) }],
      })
      addToast('success', `Sales Order ${orderNumber} created for Storer ${waveStorer}`)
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

  async function handleManualAllocate(waveNumber: string) {
    setLoading(true)
    try {
      const allocated = await waveApi.allocateWave(waveNumber, 'WAVE_PLANNER_01')
      addToast('success', `Wave ${allocated.waveNumber} manually allocated -> Picking & Cartonization triggered`)
      await refreshAll()
    } catch (err: any) {
      addToast('error', err.message)
    } finally {
      setLoading(false)
    }
  }

  async function handleFullInboundFlow() {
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

      const asn = await inboundApi.convertPoToAsn(poNumber, {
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

      const grn = await inboundApi.receiveGrnFromAsn({
        asnNumber,
        receivingDockLocation: 'DOCK-IN-01',
        receivedByOperatorId: 'OP_RCV_01',
        lines: [
          {
            skuCode: inbSku,
            goodQty: Number(inbQty),
            lpn: inbLpn,
            itemType: 'TEXTILE_ROLL',
            unitWeightKg: 18.5,
            unitVolumeCbm: 0.08,
          },
        ],
      })

      setInboundLog({ validatedAsn: asn, postedGrn: grn })
      addToast('success', `PO ${poNumber} -> ASN ${asnNumber} -> GRN posted with 15 Lottables synced`)
      await refreshAll()
    } catch (err: any) {
      addToast('error', err.message)
    } finally {
      setLoading(false)
    }
  }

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

  const totalAvailableUnits = balances.reduce((sum, b) => sum + (b.availableQty || 0), 0)
  const releasedWaveCount = waves.filter((w) => w.status === 'ALLOCATED_AND_RELEASED_TO_PICKING').length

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
            <div className="kpi-sub">{releasedWaveCount} released to Pick/Pack</div>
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
            <div className="kpi-sub">Across {balances.length} LPN/Lot rows</div>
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
                { id: 'waves', label: '1. Wave Build & Storer/SKU Allocation' },
                { id: 'inbound', label: '2. Inbound PO → ASN (15 Lottables) → GRN' },
                { id: 'putaway', label: '3. Suggested Location Engine' },
                { id: 'pickslips', label: '4. Pick Slips & Module 30 Spooler' },
                { id: 'inventory', label: '5. Live 15-Lottable Inventory' },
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
        {/* TAB 1: WAVE BUILD & STORER/SKU ALLOCATION                       */}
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
                      <div className="form-group" style={{ display: 'flex', alignItems: 'center', paddingTop: 20 }}>
                        <label style={{ display: 'flex', alignItems: 'center', gap: 8, fontSize: 12, cursor: 'pointer' }}>
                          <input
                              type="checkbox"
                              checked={skuOverrideEnabled}
                              onChange={(e) => setSkuOverrideEnabled(e.target.checked)}
                          />
                          Enable SKU-Level Rule Overrides
                        </label>
                      </div>
                    </div>

                    <button type="submit" className="btn btn-primary" style={{ width: '100%' }}>
                      Save Storer / SKU Policy
                    </button>
                  </form>
                </div>

                {/* Quick Sales Order + Scoped Wave Build */}
                <div className="card">
                  <div className="card-header">
                    <span className="card-title">Scoped Wave Build (SKU + Storer + Loc + Warehouse)</span>
                  </div>

                  <form onSubmit={handleCreateQuickOrder} style={{ marginBottom: 16, paddingBottom: 16, borderBottom: '1px solid var(--border)' }}>
                    <div className="subsection-title">Step A: Create Customer Order</div>
                    <div className="form-row">
                      <div className="form-group">
                        <label className="form-label">Order #</label>
                        <input className="form-input" value={orderNumber} onChange={(e) => setOrderNumber(e.target.value)} />
                      </div>
                      <div className="form-group">
                        <label className="form-label">SKU & Qty</label>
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
                    <button type="submit" className="btn btn-outline btn-sm">
                      + Create Order
                    </button>
                  </form>

                  <form onSubmit={handleCreateAndBuildWave}>
                    <div className="subsection-title">Step B: Build Wave & Execute Rules</div>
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
                      ▶ Create & Build Wave
                    </button>
                  </form>
                </div>
              </div>

              {/* Wave Build Results & Rule Execution Audit */}
              <div className="card">
                <div className="card-header">
                  <span className="card-title">Wave Build Executions & Rule Audit</span>
                  <span style={{ fontSize: 12, color: 'var(--text-muted)' }}>{waves.length} waves</span>
                </div>

                {waves.length === 0 ? (
                    <div className="empty-state">No waves built yet for {ctx.warehouseId}.</div>
                ) : (
                    <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
                      {waves.map((wv) => {
                        const isBuilt = wv.status !== 'BUILD_FAILED'
                        const isAllocated = wv.status === 'ALLOCATED_AND_RELEASED_TO_PICKING'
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
                              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8 }}>
                                <div>
                                  <strong style={{ color: 'var(--accent-light)', fontSize: 15 }}>{wv.waveNumber}</strong>
                                  <span style={{ marginLeft: 8, fontSize: 11, color: 'var(--text-muted)' }}>
                            {wv.appliedPolicyScope ?? 'STORER_DEFAULT'} · {wv.allocationMode}
                          </span>
                                </div>
                                <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                                  <StatusBadge status={wv.status} />
                                  {wv.status === 'BUILT_AWAITING_ALLOCATION' && (
                                      <button
                                          className="btn btn-success btn-sm"
                                          onClick={() => handleManualAllocate(wv.waveNumber)}
                                      >
                                        ✓ Allocate Now
                                      </button>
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
                                  <div className="wave-label">Created</div>
                                </div>
                                <div className={`wave-step ${isBuilt ? 'done' : 'active'}`}>
                                  <div className="wave-dot">2</div>
                                  <div className="wave-label">Rules Built</div>
                                </div>
                                <div className={`wave-step ${isAllocated ? 'done' : isBuilt ? 'active' : ''}`}>
                                  <div className="wave-dot">3</div>
                                  <div className="wave-label">Allocated</div>
                                </div>
                                <div className={`wave-step ${isAllocated ? 'active' : ''}`}>
                                  <div className="wave-dot">4</div>
                                  <div className="wave-label">Pick & Carton</div>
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
        {/* TAB 2: INBOUND PO -> ASN (15 LOTTABLE) -> VALIDATE -> GRN       */}
        {/* ═══════════════════════════════════════════════════════════════ */}
        {section === 'inbound' && (
            <div className="grid-2">
              <div className="card">
                <div className="card-header">
                  <span className="card-title">PO Acceptance → ASN Conversion (15 Lottables) → GRN</span>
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
                    <label className="form-label">Qty & Receiving LPN</label>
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

                <button className="btn btn-primary" style={{ width: '100%' }} onClick={handleFullInboundFlow} disabled={loading}>
                  Execute PO Accept → ASN Validate → Post GRN (Sync 15 Lottables)
                </button>
              </div>

              <div className="card">
                <div className="card-header">
                  <span className="card-title">Validated ASN & GRN 15-Lottable Payload</span>
                </div>
                {inboundLog ? (
                    <pre
                        style={{
                          background: 'var(--bg-primary)',
                          border: '1px solid var(--border)',
                          borderRadius: 'var(--radius-md)',
                          padding: 14,
                          fontSize: 11,
                          color: '#86efac',
                          maxHeight: 420,
                          overflow: 'auto',
                        }}
                    >
                {JSON.stringify(inboundLog, null, 2)}
              </pre>
                ) : (
                    <div className="empty-state">
                      Run the inbound workflow to inspect the validated 15-lottable ASN and GRN receipt confirmation.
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
        {/* TAB 5: LIVE 15-LOTTABLE INVENTORY                               */}
        {/* ═══════════════════════════════════════════════════════════════ */}
        {section === 'inventory' && (
            <div className="card">
              <div className="card-header">
                <span className="card-title">Live Inventory Balances & 15-Lottable Metadata</span>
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
                        <th>Location</th>
                        <th>LPN</th>
                        <th>SKU</th>
                        <th>Storer</th>
                        <th>Lot</th>
                        <th>Avail / Res / OnHand</th>
                        <th>Status</th>
                        <th>15 Lottables</th>
                      </tr>
                      </thead>
                      <tbody>
                      {balances.map((b, idx) => (
                          <tr key={b.id || `${b.locationCode}-${b.lpn}-${idx}`}>
                            <td><strong>{b.locationCode}</strong></td>
                            <td>{b.lpn}</td>
                            <td>{b.skuCode}</td>
                            <td>{b.ownerCustomerCode || ctx.tenantId}</td>
                            <td>{b.lotNumber}</td>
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
    ACCEPTED: 'green',
    VALIDATED: 'green',
    POSTED: 'green',
    BUILT_AWAITING_ALLOCATION: 'amber',
    QUEUED_ASYNC_RETRY: 'amber',
    QC_HOLD: 'amber',
    PENDING: 'amber',
    GENERATED: 'blue',
    ALLOCATED: 'blue',
    IN_PROGRESS: 'blue',
    HANDED_TO_PICKER: 'purple',
    BUILD_FAILED: 'red',
    BLOCKED: 'red',
    FAILED: 'red',
  }
  return <span className={`badge badge-${map[status] ?? 'gray'}`}>{status}</span>
}