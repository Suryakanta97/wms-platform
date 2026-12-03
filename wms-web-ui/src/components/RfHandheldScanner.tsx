import { useState } from 'react'
import {
  inboundApi,
  inventoryApi,
  pickingApi,
  putawayApi,
  type InboundReceiptRecord,
  type InventoryBalance,
  type PickNextTaskResponse,
  type PickSlipDocument,
  type SuggestedLocationResponse,
  type ToastMessage,
} from '../api/gateway'

// ═══════════════════════════════════════════════════════════════
// RF Handheld Scanner Screen
// Designed for small-screen, one-handed use by warehouse operators
// Uses large touch targets and high-contrast visual feedback
// ═══════════════════════════════════════════════════════════════

export function RfHandheldScanner() {
  const [activeView, setActiveView] = useState<'scan' | 'receive' | 'putaway' | 'result' | 'slip' | 'task'>('scan')
  const [barcode, setBarcode] = useState('')
  const [scannedResult, setScannedResult] = useState<InventoryBalance | null>(null)
  const [currentTask, setCurrentTask] = useState<PickNextTaskResponse | null>(null)
  const [currentSlip, setCurrentSlip] = useState<PickSlipDocument | null>(null)
  const [toasts, setToasts] = useState<ToastMessage[]>([])
  const [isScanning, setIsScanning] = useState(false)
  const [pickerId, setPickerId] = useState('OP_RDT_01')
  const [history, setHistory] = useState<Array<{ type: string; code: string; time: string; result: string }>>([])

  // F2: Editable Receipt -> Finalize to LOTLOCID state
  const [rcvAsn, setRcvAsn] = useState('ASN-2026-9001')
  const [activeReceipt, setActiveReceipt] = useState<InboundReceiptRecord | null>(null)
  const [rcvEditGoodQty, setRcvEditGoodQty] = useState<number>(10)
  const [rcvEditDamagedQty, setRcvEditDamagedQty] = useState<number>(0)
  const [rcvEditLpn, setRcvEditLpn] = useState('LPN-ROLL-2026-01')

  // F3: Suggested Putaway state
  const [putSku, setPutSku] = useState('FAB-SJ-180GSM-GRG')
  const [putLpn, setPutLpn] = useState('LPN-ROLL-2026-01')
  const [putLot, setPutLot] = useState('LOT-2026-A1')
  const [putQty, setPutQty] = useState<number>(10)
  const [putItemType, setPutItemType] = useState('TEXTILE_ROLL')
  const [suggestion, setSuggestion] = useState<SuggestedLocationResponse | null>(null)
  const [destBin, setDestBin] = useState('')

  // F4: RDT Scan-Validated Pick Confirmation (Loc -> ID -> SKU -> Qty) & Pack/Stage
  const [scanLoc, setScanLoc] = useState('')
  const [scanLpn, setScanLpn] = useState('')
  const [scanSku, setScanSku] = useState('')
  const [scanQty, setScanQty] = useState<number>(0)
  const [requiresSorting, setRequiresSorting] = useState(false)
  const [idempotencyToken, setIdempotencyToken] = useState('')
  const [rdtConfirmed, setRdtConfirmed] = useState(false)
  const [packStaged, setPackStaged] = useState(false)

  function addToast(type: ToastMessage['type'], text: string) {
    const id = Math.random().toString(36).slice(2)
    setToasts((prev) => [...prev, { id, type, text }])
    setTimeout(() => setToasts((prev) => prev.filter((t) => t.id !== id)), 3500)
  }

  async function handleScan(code: string) {
    if (!code.trim()) return
    setIsScanning(true)
    setBarcode(code)

    try {
      const results = await inventoryApi.balances({ lpn: code.trim(), skuCode: code.trim() })
      if (results.length > 0) {
        const bal = results[0]
        setScannedResult(bal)
        setActiveView('result')
        addToast('success', `Found: ${bal.skuCode} @ ${bal.locationCode}`)
        setHistory((h) => [
          { type: 'INVENTORY', code, time: new Date().toLocaleTimeString(), result: `${bal.skuCode} @ ${bal.locationCode}` },
          ...h.slice(0, 19),
        ])
      } else {
        const slipResp = await pickingApi.generatePickSlip({ pickTaskNumbers: [code.trim()], autoSpoolToPrinter: false })
        if (slipResp && slipResp.pickSlipNumber) {
          setCurrentSlip(slipResp)
          setActiveView('slip')
          addToast('info', `Pick slip ${slipResp.pickSlipNumber} retrieved`)
          setHistory((h) => [
            { type: 'SLIP', code, time: new Date().toLocaleTimeString(), result: slipResp.pickSlipNumber },
            ...h.slice(0, 19),
          ])
        } else {
          addToast('error', `No record found for "${code}"`)
        }
      }
    } catch (e: any) {
      addToast('error', `Scan failed: ${e.message}`)
    } finally {
      setIsScanning(false)
    }
  }

  async function claimNextTask() {
    try {
      const resp = await pickingApi.nextTask({
        pickerOperatorId: pickerId,
        currentLocationCode: 'Z-PICK-A01-B1',
        autoClaimTask: true,
        includePickSlip: true,
      })
      if (resp.taskAvailable) {
        setCurrentTask(resp)
        setCurrentSlip(resp.pickSlip ?? null)
        setScanLoc(resp.locationCode ?? '')
        setScanLpn(resp.sourceLpn ?? '')
        setScanSku(resp.skuCode ?? '')
        setScanQty(resp.quantityToPick ?? 1)
        setIdempotencyToken(`IDEM-${resp.pickTaskNumber}-${Date.now()}`)
        setRdtConfirmed(false)
        setPackStaged(false)
        setActiveView('task')
        addToast('success', `Task ${resp.pickTaskNumber} assigned @ ${resp.locationCode}`)
        setHistory((h) => [
          { type: 'TASK', code: '-', time: new Date().toLocaleTimeString(), result: `${resp.pickTaskNumber} @ ${resp.locationCode}` },
          ...h.slice(0, 19),
        ])
      } else {
        addToast('info', resp.message || 'No open pick tasks available')
      }
    } catch (e: any) {
      addToast('error', e.message)
    }
  }

  // F4: Idempotent RDT Pick Confirmation (Loc -> ID -> SKU -> Qty)
  async function handleConfirmRdtPick(e: React.FormEvent) {
    e.preventDefault()
    if (!currentTask?.pickTaskNumber) return
    try {
      const res = await pickingApi.confirmRdtPick(
          currentTask.pickTaskNumber,
          {
            scannedLocationCode: scanLoc,
            scannedLpn: scanLpn,
            scannedSkuCode: scanSku,
            pickedQty: Number(scanQty),
            pickerOperatorId: pickerId,
            requiresSorting,
          },
          idempotencyToken
      )
      const isReplay = Boolean(res.idempotentReplay)
      setRdtConfirmed(true)
      addToast(
          isReplay ? 'info' : 'success',
          isReplay
              ? `Idempotent replay: ${currentTask.pickTaskNumber} already confirmed`
              : `RDT Pick Confirmed (${scanQty} × ${scanSku}) -> ${requiresSorting ? 'Sorting FN-805' : 'Packing'}`
      )
      setHistory((h) => [
        {
          type: isReplay ? 'RDT_REPLAY' : 'RDT_PICK',
          code: currentTask.pickTaskNumber!,
          time: new Date().toLocaleTimeString(),
          result: `${scanQty} × ${scanSku}`,
        },
        ...h.slice(0, 19),
      ])
    } catch (e: any) {
      addToast('error', `RDT Pick failed: ${e.message}`)
    }
  }

  // F4 Step 12-14: Sort (FN-805 PTL), Pack Confirm & Move to Outbound Staging
  async function handlePackConfirmAndStage() {
    if (!currentTask?.orderNumber) {
      addToast('error', 'No Sales Order attached to active pick task')
      return
    }
    try {
      const res = await pickingApi.sortPackAndStage(currentTask.orderNumber, {
        sortedViaPtl: requiresSorting,
        stagingLaneCode: 'STAGE-OUT-01',
        lpn: scanLpn,
        skuCode: scanSku,
        lotNumber: currentTask.lotNumber,
        uom: currentTask.uom,
        fromLocationCode: scanLoc,
        quantity: Number(scanQty),
      })
      setPackStaged(true)
      addToast('success', `Packed (${res.cartonLpn}) & moved to ${res.stagingLaneCode}`)
      setHistory((h) => [
        {
          type: 'PACK_STAGE',
          code: currentTask.orderNumber!,
          time: new Date().toLocaleTimeString(),
          result: `${res.cartonLpn} -> ${res.stagingLaneCode}`,
        },
        ...h.slice(0, 19),
      ])
    } catch (e: any) {
      addToast('error', `Pack & Stage failed: ${e.message}`)
    }
  }

  // F2: Acknowledge Receipt from Validated ASN
  async function handleAckReceiptFromAsn() {
    if (!rcvAsn.trim()) return
    try {
      const rcp = await inboundApi.createReceiptFromAsn(rcvAsn.trim(), {
        dockLocationCode: 'DOCK-IN-01',
        operatorId: pickerId,
      })
      setActiveReceipt(rcp)
      if (rcp.details?.[0]) {
        setRcvEditGoodQty(rcp.details[0].receivedGoodQty)
        setRcvEditDamagedQty(rcp.details[0].receivedDamagedQty)
        setRcvEditLpn(rcp.details[0].lpn)
        setPutSku(rcp.details[0].skuCode)
        setPutLot(rcp.details[0].lotNumber)
      }
      addToast('success', `Receipt ${rcp.receiptNumber} acknowledged (editable before Finalize)`)
      setHistory((h) => [
        { type: 'RCP_ACK', code: rcp.receiptNumber, time: new Date().toLocaleTimeString(), result: `ASN ${rcvAsn}` },
        ...h.slice(0, 19),
      ])
    } catch (e: any) {
      addToast('error', e.message)
    }
  }

  // F2: Edit Line Qty/LPN & Finalize Receipt to LOTLOCID Inventory
  async function handleFinalizeReceiptToLotLocId(e: React.FormEvent) {
    e.preventDefault()
    if (!activeReceipt) return
    try {
      await inboundApi.editReceiptLine(activeReceipt.receiptNumber, 1, {
        receivedGoodQty: Number(rcvEditGoodQty),
        receivedDamagedQty: Number(rcvEditDamagedQty),
        lpn: rcvEditLpn,
      })
      const finalized = await inboundApi.finalizeReceipt(activeReceipt.receiptNumber, pickerId)
      setActiveReceipt(finalized)
      setPutLpn(rcvEditLpn)
      setPutQty(Number(rcvEditGoodQty))
      const createdKeys = (finalized.lotxlocxidsCreated ?? []).join(', ')
      addToast('success', `Finalized ${finalized.receiptNumber} -> LOTLOCID (${createdKeys || 'POSTED'})`)
      setHistory((h) => [
        { type: 'LOTLOCID', code: finalized.receiptNumber, time: new Date().toLocaleTimeString(), result: createdKeys || 'COMPLETED' },
        ...h.slice(0, 19),
      ])
    } catch (e: any) {
      addToast('error', e.message)
    }
  }

  // F3: Directed Putaway via Suggested Location Engine
  async function fetchSuggestedBin() {
    try {
      const res = await putawayApi.suggestLocation({
        skuCode: putSku,
        itemType: putItemType,
        packageSizeClass: 'LARGE_CARTON',
        quantity: Number(putQty),
        unitWeightKg: 18.5,
        unitVolumeCbm: 0.08,
      })
      setSuggestion(res)
      setDestBin(res.primaryRecommendedLocation.locationCode)
      addToast('success', `Target Bin: ${res.primaryRecommendedLocation.locationCode}`)
    } catch (e: any) {
      addToast('error', e.message)
    }
  }

  async function confirmPutaway(e: React.FormEvent) {
    e.preventDefault()
    if (!destBin.trim()) return
    try {
      await inventoryApi.moveStock({
        movementType: 'PUTAWAY',
        skuCode: putSku,
        uom: 'ROLL',
        lpn: putLpn,
        lotNumber: putLot,
        fromLocationCode: 'DOCK-IN-01',
        toLocationCode: destBin.trim(),
        quantity: Number(putQty),
        operatorId: pickerId,
      })
      addToast('success', `Putaway complete: ${putLpn} -> ${destBin}`)
      setHistory((h) => [
        { type: 'PUTAWAY', code: putLpn, time: new Date().toLocaleTimeString(), result: `-> ${destBin}` },
        ...h.slice(0, 19),
      ])
      setSuggestion(null)
    } catch (e: any) {
      addToast('error', e.message)
    }
  }

  async function confirmQuickPickFromLookup(locationCode: string, skuCode: string, qty: number) {
    try {
      await inventoryApi.moveStock({
        movementType: 'PICK',
        skuCode,
        uom: 'EACH',
        lpn: scannedResult?.lpn ?? '',
        fromLocationCode: locationCode,
        toLocationCode: 'PACK-STATION-01',
        quantity: qty,
        operatorId: pickerId,
      })
      addToast('success', `Picked ${qty} × ${skuCode} from ${locationCode}`)
      setHistory((h) => [
        { type: 'PICK_CONFIRM', code: skuCode, time: new Date().toLocaleTimeString(), result: `+${qty} packed` },
        ...h.slice(0, 19),
      ])
    } catch (e: any) {
      addToast('error', `Pick confirm failed: ${e.message}`)
    }
  }

  return (
      <div className="scanner-page">
        {/* Toast container */}
        <div className="toast-container">
          {toasts.map((t) => (
              <div key={t.id} className={`toast ${t.type}`}>
                <span>{t.type === 'success' ? '✓' : t.type === 'error' ? '✗' : 'ℹ'}</span>
                {t.text}
              </div>
          ))}
        </div>

        {/* Header */}
        <div style={{ textAlign: 'center', marginBottom: 14 }}>
          <div style={{ fontSize: 14, color: 'var(--text-muted)', letterSpacing: 1, textTransform: 'uppercase' }}>
            WMS RDT Handheld Terminal
          </div>
          <div style={{ fontSize: 12, color: 'var(--text-muted)', marginTop: 6 }}>
            Operator:{' '}
            <input
                value={pickerId}
                onChange={(e) => setPickerId(e.target.value)}
                style={{
                  background: 'var(--bg-card)',
                  border: '1px solid var(--border)',
                  borderRadius: 4,
                  color: 'var(--text-primary)',
                  fontSize: 12,
                  padding: '2px 8px',
                  width: 110,
                  textAlign: 'center',
                }}
            />
          </div>
        </div>

        {/* Function Keys */}
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(4, 1fr)', gap: 6, marginBottom: 16 }}>
          <button
              className={`btn btn-sm ${activeView === 'scan' ? 'btn-primary' : 'btn-outline'}`}
              style={{ justifyContent: 'center', height: 40 }}
              onClick={() => setActiveView('scan')}
          >
            F1 Scan
          </button>
          <button
              className={`btn btn-sm ${activeView === 'receive' ? 'btn-primary' : 'btn-outline'}`}
              style={{ justifyContent: 'center', height: 40 }}
              onClick={() => setActiveView('receive')}
          >
            F2 RCV
          </button>
          <button
              className={`btn btn-sm ${activeView === 'putaway' ? 'btn-primary' : 'btn-outline'}`}
              style={{ justifyContent: 'center', height: 40 }}
              onClick={() => setActiveView('putaway')}
          >
            F3 Put
          </button>
          <button
              className={`btn btn-sm ${activeView === 'task' ? 'btn-primary' : 'btn-outline'}`}
              style={{ justifyContent: 'center', height: 40 }}
              onClick={claimNextTask}
          >
            F4 Pick
          </button>
        </div>

        {/* F1: Scan Area */}
        {activeView === 'scan' && (
            <>
              <div
                  className={`scan-area ${isScanning ? 'scanning' : ''}`}
                  onClick={() => handleScan(barcode)}
                  role="button"
                  aria-label="Simulate barcode scan"
                  style={{ touchAction: 'manipulation' }}
              >
                <div className="scan-icon">{isScanning ? '🔍' : '📷'}</div>
                <div className="scan-text">{isScanning ? 'Processing…' : 'Tap to scan LOTLOCID / LPN / SKU'}</div>
              </div>

              <div className="form-group">
                <label className="form-label">Enter Barcode / LPN / SKU / Task #</label>
                <input
                    className="form-input"
                    value={barcode}
                    onChange={(e) => setBarcode(e.target.value.toUpperCase())}
                    onKeyDown={(e) => e.key === 'Enter' && handleScan(barcode)}
                    placeholder="e.g., LPN-ROLL-2026-01 or FAB-SJ-180GSM-GRG"
                    autoFocus
                    style={{ fontSize: 16, textAlign: 'center', letterSpacing: 1 }}
                />
              </div>

              <button
                  className="btn btn-primary btn-lg"
                  style={{ width: '100%', marginBottom: 12, height: 52, fontSize: 15, justifyContent: 'center' }}
                  onClick={() => handleScan(barcode)}
              >
                🔍 Scan Barcode
              </button>

              <button
                  className="btn btn-outline btn-lg"
                  style={{ width: '100%', marginBottom: 20, height: 52, fontSize: 15, justifyContent: 'center' }}
                  onClick={claimNextTask}
              >
                🎯 Claim Next RDT Pick Task
              </button>

              <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
                <QuickChip label="LPN-" onClick={() => setBarcode('LPN-')} />
                <QuickChip label="FAB-" onClick={() => setBarcode('FAB-')} />
                <QuickChip label="LOT-" onClick={() => setBarcode('LOT-')} />
                <QuickChip label="PK-" onClick={() => setBarcode('PK-')} />
              </div>
            </>
        )}

        {/* F2: Receipt Ack -> Edit Qty -> Finalize to LOTLOCID Inventory */}
        {activeView === 'receive' && (
            <div className="result-card">
              <div className="card-header">
                <span className="card-title">Receipt Ack → Edit Qty → Finalize (LOTLOCID)</span>
                {activeReceipt && <Badge value={activeReceipt.status} />}
              </div>

              <div className="form-group">
                <label className="form-label">Validated ASN #</label>
                <input className="form-input" value={rcvAsn} onChange={(e) => setRcvAsn(e.target.value)} required />
              </div>

              <button
                  type="button"
                  className="btn btn-primary"
                  style={{ width: '100%', justifyContent: 'center', marginBottom: 14, height: 46 }}
                  onClick={handleAckReceiptFromAsn}
              >
                1. Acknowledge Receipt from ASN
              </button>

              {activeReceipt && (
                  <form onSubmit={handleFinalizeReceiptToLotLocId}>
                    <div style={{ fontSize: 12, color: 'var(--text-secondary)', marginBottom: 10 }}>
                      Receipt: <strong style={{ color: 'var(--accent-light)' }}>{activeReceipt.receiptNumber}</strong> · Storer:{' '}
                      <strong>{activeReceipt.ownerCustomerCode}</strong>
                    </div>

                    <div className="form-row">
                      <div className="form-group">
                        <label className="form-label">Edit Good Qty</label>
                        <input
                            className="form-input"
                            type="number"
                            value={rcvEditGoodQty}
                            onChange={(e) => setRcvEditGoodQty(Number(e.target.value))}
                            disabled={activeReceipt.status === 'COMPLETED'}
                        />
                      </div>
                      <div className="form-group">
                        <label className="form-label">Damaged Qty</label>
                        <input
                            className="form-input"
                            type="number"
                            value={rcvEditDamagedQty}
                            onChange={(e) => setRcvEditDamagedQty(Number(e.target.value))}
                            disabled={activeReceipt.status === 'COMPLETED'}
                        />
                      </div>
                    </div>

                    <div className="form-group">
                      <label className="form-label">Assign LPN / ID</label>
                      <input
                          className="form-input"
                          value={rcvEditLpn}
                          onChange={(e) => setRcvEditLpn(e.target.value)}
                          disabled={activeReceipt.status === 'COMPLETED'}
                          required
                      />
                    </div>

                    <button
                        type="submit"
                        className="btn btn-success btn-lg"
                        style={{ width: '100%', justifyContent: 'center', height: 52 }}
                        disabled={activeReceipt.status === 'COMPLETED'}
                    >
                      {activeReceipt.status === 'COMPLETED'
                          ? '✓ Finalized to LOTLOCID (COMPLETED)'
                          : '2. Finalize Receipt → Post to LOTLOCID'}
                    </button>
                  </form>
              )}
            </div>
        )}

        {/* F3: Directed Putaway via Suggested Location Engine */}
        {activeView === 'putaway' && (
            <form className="result-card" onSubmit={confirmPutaway}>
              <div className="card-header">
                <span className="card-title">Suggested Location Directed Putaway</span>
              </div>
              <div className="form-row">
                <div className="form-group">
                  <label className="form-label">LPN</label>
                  <input className="form-input" value={putLpn} onChange={(e) => setPutLpn(e.target.value)} required />
                </div>
                <div className="form-group">
                  <label className="form-label">SKU</label>
                  <input className="form-input" value={putSku} onChange={(e) => setPutSku(e.target.value)} required />
                </div>
              </div>
              <div className="form-row">
                <div className="form-group">
                  <label className="form-label">Qty & Lot</label>
                  <div style={{ display: 'flex', gap: 6 }}>
                    <input
                        className="form-input"
                        type="number"
                        style={{ width: 70 }}
                        value={putQty}
                        onChange={(e) => setPutQty(Number(e.target.value))}
                    />
                    <input className="form-input" value={putLot} onChange={(e) => setPutLot(e.target.value)} />
                  </div>
                </div>
                <div className="form-group">
                  <label className="form-label">Item Type</label>
                  <select className="form-select" value={putItemType} onChange={(e) => setPutItemType(e.target.value)}>
                    <option value="TEXTILE_ROLL">TEXTILE_ROLL</option>
                    <option value="AMBIENT">AMBIENT</option>
                    <option value="COLD_CHAIN">COLD_CHAIN</option>
                    <option value="BULK">BULK</option>
                  </select>
                </div>
              </div>

              <button
                  type="button"
                  className="btn btn-primary"
                  style={{ width: '100%', justifyContent: 'center', marginBottom: 12 }}
                  onClick={fetchSuggestedBin}
              >
                📍 Get Suggested Bin Location
              </button>

              {suggestion && (
                  <div
                      style={{
                        background: 'var(--bg-primary)',
                        border: '1px solid var(--accent)',
                        borderRadius: 'var(--radius-sm)',
                        padding: 12,
                        marginBottom: 12,
                      }}
                  >
                    <div style={{ fontSize: 11, color: 'var(--text-muted)' }}>RECOMMENDED LOCATION</div>
                    <div style={{ fontSize: 20, fontWeight: 800, color: 'var(--accent-light)' }}>
                      {suggestion.primaryRecommendedLocation.locationCode}
                    </div>
                    <div style={{ fontSize: 11, color: 'var(--text-secondary)' }}>
                      {suggestion.primaryRecommendedLocation.selectionReason}
                    </div>
                  </div>
              )}

              <div className="form-group">
                <label className="form-label">Scan Target Bin to Confirm</label>
                <input
                    className="form-input"
                    value={destBin}
                    onChange={(e) => setDestBin(e.target.value)}
                    placeholder="Scan target bin..."
                    required
                />
              </div>

              <button type="submit" className="btn btn-success btn-lg" style={{ width: '100%', justifyContent: 'center', height: 52 }}>
                ✓ Confirm Putaway Scan
              </button>
            </form>
        )}

        {/* Result View (LOTLOCID + 15-Lottable Grid) */}
        {activeView === 'result' && scannedResult && (
            <div>
              <button className="btn btn-outline btn-sm" onClick={() => setActiveView('scan')} style={{ marginBottom: 16 }}>
                ← Back to Scanner
              </button>

              <div className="result-card">
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 12 }}>
                  <span className="card-title">LOTLOCID Stock Lookup</span>
                  <Badge value={scannedResult.stockStatus} />
                </div>

                <ResultRow
                    label="LOTLOCID"
                    value={
                        scannedResult.lotxlocxid ||
                        `${scannedResult.lotNumber ?? 'NONE'}|${scannedResult.locationCode}|${scannedResult.lpn}`
                    }
                />
                <ResultRow label="Location" value={scannedResult.locationCode} />
                <ResultRow label="LPN" value={scannedResult.lpn} />
                <ResultRow label="SKU" value={scannedResult.skuCode} />
                <ResultRow label="UOM" value={scannedResult.uom} />
                <ResultRow label="Lot" value={scannedResult.lotNumber ?? 'NONE'} />
                <ResultRow label="Expiry" value={scannedResult.expiryDate ?? 'N/A'} />
                <ResultRow label="Owner" value={scannedResult.ownerCustomerCode ?? '—'} />

                <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr 1fr', gap: 8, marginTop: 12 }}>
                  <MiniStat label="Available" value={scannedResult.availableQty} color="green" />
                  <MiniStat label="Reserved" value={scannedResult.reservedQty} color="blue" />
                  <MiniStat label="Blocked" value={scannedResult.blockedQty} color="amber" />
                </div>

                {scannedResult.lottables && Object.keys(scannedResult.lottables).length > 0 && (
                    <>
                      <div className="subsection-title" style={{ marginTop: 16 }}>15-Lottable Metadata</div>
                      <div className="lottables-grid">
                        {Object.entries(scannedResult.lottables)
                            .sort(([a], [b]) => a.localeCompare(b))
                            .map(([k, v]) => (
                                <div key={k} className="lottable-cell">
                                  <div className="lottable-key">{k}</div>
                                  <div className="lottable-val">{String(v)}</div>
                                </div>
                            ))}
                      </div>
                    </>
                )}

                <div style={{ marginTop: 20, display: 'flex', gap: 8 }}>
                  <button
                      className="btn btn-success"
                      style={{ flex: 1, height: 52, justifyContent: 'center' }}
                      onClick={() => confirmQuickPickFromLookup(scannedResult.locationCode, scannedResult.skuCode, 1)}
                  >
                    ✓ Quick Pick (1)
                  </button>
                  <button
                      className="btn btn-outline"
                      style={{ flex: 1, height: 52, justifyContent: 'center' }}
                      onClick={() => setActiveView('scan')}
                  >
                    New Scan
                  </button>
                </div>
              </div>
            </div>
        )}

        {/* F4: RDT Task View with Loc -> ID -> SKU -> Qty Scan Validation, Idempotency & Pack/Stage */}
        {activeView === 'task' && currentTask && (
            <div>
              <button className="btn btn-outline btn-sm" onClick={() => setActiveView('scan')} style={{ marginBottom: 16 }}>
                ← Back
              </button>

              <form className="result-card" onSubmit={handleConfirmRdtPick}>
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 12 }}>
                  <span className="card-title">RDT Pick (FN-839 / FN-1020)</span>
                  <Badge value={packStaged ? 'PACK_CONFIRMED_AND_STAGED' : rdtConfirmed ? 'COMPLETED' : (currentTask.taskStatus ?? 'IN_PROGRESS')} />
                </div>

                <ResultRow label="Task #" value={currentTask.pickTaskNumber ?? '—'} />
                <ResultRow label="Wave" value={currentTask.waveNumber ?? '—'} />
                <ResultRow label="Order" value={currentTask.orderNumber ?? '—'} />
                <ResultRow label="Suggested Loc" value={currentTask.locationCode ?? '—'} />
                <ResultRow label="Expected LPN / ID" value={currentTask.sourceLpn ?? '—'} />
                <ResultRow label="SKU & Target Qty" value={`${currentTask.skuCode ?? '—'} (${currentTask.quantityToPick ?? 0})`} />
                <ResultRow label="Walk Distance" value={`${currentTask.estimatedWalkDistanceMeters ?? 0}m`} />

                <div className="subsection-title" style={{ marginTop: 14 }}>
                  Scan Validation: Loc → ID → SKU → Qty
                </div>
                <div className="form-row">
                  <div className="form-group">
                    <label className="form-label">1. Scan Loc</label>
                    <input className="form-input" value={scanLoc} onChange={(e) => setScanLoc(e.target.value)} required />
                  </div>
                  <div className="form-group">
                    <label className="form-label">2. Scan LPN / ID</label>
                    <input className="form-input" value={scanLpn} onChange={(e) => setScanLpn(e.target.value)} />
                  </div>
                </div>
                <div className="form-row">
                  <div className="form-group">
                    <label className="form-label">3. Scan SKU</label>
                    <input className="form-input" value={scanSku} onChange={(e) => setScanSku(e.target.value)} required />
                  </div>
                  <div className="form-group">
                    <label className="form-label">4. Picked Qty</label>
                    <input
                        className="form-input"
                        type="number"
                        value={scanQty}
                        onChange={(e) => setScanQty(Number(e.target.value))}
                        required
                    />
                  </div>
                </div>

                <label style={{ display: 'flex', alignItems: 'center', gap: 8, fontSize: 12, marginBottom: 14, cursor: 'pointer' }}>
                  <input
                      type="checkbox"
                      checked={requiresSorting}
                      onChange={(e) => setRequiresSorting(e.target.checked)}
                  />
                  Route via Sorting / Consolidation (FN-805 PTL)
                </label>

                <button
                    type="submit"
                    className="btn btn-success btn-lg"
                    style={{ width: '100%', height: 52, justifyContent: 'center' }}
                >
                  {rdtConfirmed ? '✓ Confirmed (Tap to Test Idempotent Retry)' : '✓ Confirm RDT Pick (Idempotent)'}
                </button>

                {rdtConfirmed && (
                    <button
                        type="button"
                        className="btn btn-primary btn-lg"
                        style={{ width: '100%', marginTop: 10, height: 52, justifyContent: 'center' }}
                        onClick={handlePackConfirmAndStage}
                        disabled={packStaged}
                    >
                      {packStaged
                          ? '✓ Packed & Moved to STAGE-OUT-01'
                          : '📦 Pack Confirm & Move to Staging (STAGE-OUT-01)'}
                    </button>
                )}

                {currentTask.pickSlip && (
                    <button
                        type="button"
                        className="btn btn-outline"
                        style={{ width: '100%', marginTop: 10, height: 46, justifyContent: 'center' }}
                        onClick={() => {
                          setCurrentSlip(currentTask.pickSlip!)
                          setActiveView('slip')
                        }}
                    >
                      🖨️ View Full Pick Slip ({currentTask.pickSlip.pickSlipNumber})
                    </button>
                )}
              </form>
            </div>
        )}

        {/* Slip View */}
        {activeView === 'slip' && currentSlip && (
            <div>
              <button className="btn btn-outline btn-sm" onClick={() => setActiveView('task')} style={{ marginBottom: 16 }}>
                ← Back to Task
              </button>

              <div className="result-card">
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 12 }}>
                  <span className="card-title">Warehouse Pick Slip</span>
                  <Badge value={currentSlip.printSpoolStatus ?? 'GENERATED'} />
                </div>

                <ResultRow label="Slip #" value={currentSlip.pickSlipNumber} />
                <ResultRow label="Type" value={currentSlip.slipType} />
                <ResultRow label="Wave" value={currentSlip.waveNumber ?? '—'} />
                <ResultRow label="Picker" value={currentSlip.assignedPickerName ?? currentSlip.assignedPickerId ?? '—'} />
                <ResultRow label="Lines" value={`${currentSlip.totalPickLines} lines`} />
                <ResultRow label="Total Units" value={currentSlip.totalUnitsToPick} />
                <ResultRow label="Printer" value={currentSlip.assignedPrinterCode ?? '—'} />
                <ResultRow label="Job #" value={currentSlip.printSpoolJobNumber ?? '—'} />

                <div className="subsection-title" style={{ marginTop: 16 }}>Pick Lines (Serpentine Order)</div>
                <div style={{ maxHeight: 200, overflowY: 'auto' }}>
                  <table className="data-table">
                    <thead>
                    <tr>
                      <th>#</th>
                      <th>Location</th>
                      <th>SKU</th>
                      <th>Qty</th>
                      <th>Lot</th>
                    </tr>
                    </thead>
                    <tbody>
                    {currentSlip.lines.map((line) => (
                        <tr key={line.walkSequence}>
                          <td>{line.walkSequence}</td>
                          <td><strong>{line.locationCode}</strong></td>
                          <td>{line.skuCode}</td>
                          <td>{line.quantityToPick}</td>
                          <td style={{ color: 'var(--text-muted)' }}>{line.lotNumber ?? '—'}</td>
                        </tr>
                    ))}
                    </tbody>
                  </table>
                </div>

                <div style={{ marginTop: 16, display: 'flex', gap: 8 }}>
                  <button
                      className="btn btn-outline"
                      style={{ flex: 1, height: 50, justifyContent: 'center' }}
                      onClick={() => setActiveView('task')}
                  >
                    ← Back
                  </button>
                  <button
                      className="btn btn-primary"
                      style={{ flex: 1, height: 50, justifyContent: 'center' }}
                      onClick={() => {
                        if (currentSlip.printableHandoverSheet) {
                          navigator.clipboard?.writeText(currentSlip.printableHandoverSheet)
                        }
                        addToast('success', 'Handover sheet copied to clipboard')
                      }}
                  >
                    📋 Copy Slip
                  </button>
                </div>
              </div>
            </div>
        )}

        {/* History */}
        {history.length > 0 && activeView !== 'scan' && (
            <div style={{ marginTop: 20 }}>
              <div className="card">
                <div className="card-header">
                  <span className="card-title">Recent Scans & Actions</span>
                  <button className="btn btn-outline btn-sm" onClick={() => setHistory([])}>Clear</button>
                </div>
                <div style={{ maxHeight: 160, overflowY: 'auto' }}>
                  {history.map((h, i) => (
                      <div
                          key={i}
                          style={{
                            display: 'flex',
                            justifyContent: 'space-between',
                            padding: '6px 0',
                            borderBottom: i < history.length - 1 ? '1px solid var(--border)' : 'none',
                            fontSize: 12,
                          }}
                      >
                        <span><strong style={{ color: 'var(--accent-light)' }}>{h.type}</strong> · {h.code}</span>
                        <span style={{ color: 'var(--text-muted)' }}>{h.result} · {h.time}</span>
                      </div>
                  ))}
                </div>
              </div>
            </div>
        )}
      </div>
  )
}

function ResultRow({ label, value }: { label: string; value: string | number }) {
  return (
      <div className="result-row">
        <span className="result-label">{label}</span>
        <span className="result-value">{String(value)}</span>
      </div>
  )
}

function MiniStat({ label, value, color }: { label: string; value: number; color: string }) {
  const colors: Record<string, string> = { green: 'var(--success)', blue: 'var(--info)', amber: 'var(--warning)' }
  return (
      <div
          style={{
            textAlign: 'center',
            padding: '8px 4px',
            background: 'var(--bg-primary)',
            borderRadius: 'var(--radius-sm)',
            border: `1px solid ${colors[color] || 'var(--border)'}`,
          }}
      >
        <div style={{ fontSize: 10, color: 'var(--text-muted)', textTransform: 'uppercase' }}>{label}</div>
        <div style={{ fontSize: 18, fontWeight: 700, color: colors[color] }}>{value}</div>
      </div>
  )
}

function Badge({ value }: { value: string }) {
  const map: Record<string, string> = {
    AVAILABLE: 'green',
    QC_HOLD: 'amber',
    DAMAGED_HOLD: 'red',
    BLOCKED: 'red',
    IN_TRANSIT: 'blue',
    ALLOCATED: 'blue',
    PENDING: 'amber',
    OPEN: 'blue',
    OPEN_FOR_RECEIVING: 'amber',
    SPOOLED: 'green',
    QUEUED_ASYNC_RETRY: 'amber',
    SKIPPED: 'gray',
    GENERATED: 'blue',
    HANDED_TO_PICKER: 'purple',
    IN_PROGRESS: 'blue',
    COMPLETED: 'green',
    PACK_CONFIRMED_AND_STAGED: 'green',
    BUILD_FAILED: 'red',
    BUILT_AWAITING_ALLOCATION: 'amber',
    ALLOCATED_AND_RELEASED_TO_PICKING: 'green',
    WAVE_RELEASED: 'green',
    ACCEPTED: 'green',
    VALIDATED: 'green',
    POSTED: 'green',
  }
  return <span className={`badge badge-${map[value] ?? 'gray'}`}>{value}</span>
}

function QuickChip({ label, onClick }: { label: string; onClick: () => void }) {
  return (
      <button className="btn btn-outline btn-sm" onClick={onClick} style={{ padding: '8px 12px' }}>
        {label}
      </button>
  )
}