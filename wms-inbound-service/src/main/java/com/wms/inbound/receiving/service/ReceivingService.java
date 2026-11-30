package com.wms.inbound.receiving.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.inbound.asn.model.AdvanceShippingNotice;
import com.wms.inbound.asn.service.AdvanceShippingNoticeService;
import com.wms.inbound.po.service.PurchaseOrderService;
import com.wms.inbound.receiving.dto.ReceiveGoodsRequest;
import com.wms.inbound.receiving.model.GoodsReceipt;
import com.wms.inbound.receiving.model.GoodsReceiptLine;
import com.wms.inbound.receiving.repository.GoodsReceiptRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ReceivingService {

    private static final String INBOUND_TOPIC = "wms.inbound.events";

    private final GoodsReceiptRepository grnRepository;
    private final AdvanceShippingNoticeService asnService;
    private final PurchaseOrderService purchaseOrderService;
    private final OutboxPublisher outboxPublisher;

    @Transactional
    public GoodsReceipt receiveGoods(ReceiveGoodsRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        grnRepository.findByTenantIdAndWarehouseIdAndGrnNumber(tenantId, warehouseId, req.getGrnNumber())
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("GRN already exists: " + req.getGrnNumber());
                });

        String receiptType = req.getReceiptType() != null ? req.getReceiptType().toUpperCase() : "ASN_RECEIPT";
        validateReceiptReferences(receiptType, req);

        // Enrich supplier/PO details from ASN if receiving against an ASN
        String resolvedSupplier = req.getSupplierCode();
        String resolvedPo = req.getPoNumber();
        if ("ASN_RECEIPT".equals(receiptType)) {
            AdvanceShippingNotice asn = asnService.getByAsnNumber(req.getAsnNumber());
            if (resolvedSupplier == null || resolvedSupplier.isBlank()) {
                resolvedSupplier = asn.getSupplierCode();
            }
            if (resolvedPo == null || resolvedPo.isBlank()) {
                resolvedPo = asn.getPoNumber();
            }
        }

        boolean anyQcHold = false;

        for (GoodsReceiptLine line : req.getLines()) {
            double good = line.getGoodQty() != null ? line.getGoodQty() : 0.0;
            double damaged = line.getDamagedQty() != null ? line.getDamagedQty() : 0.0;

            if (good <= 0.0 && damaged <= 0.0) {
                throw new IllegalArgumentException(
                        "Line " + line.getLineNumber() + " must have either goodQty > 0 or damagedQty > 0");
            }

            // Auto-generate License Plate Number (LPN) if not pre-printed/scanned
            if (line.getLpn() == null || line.getLpn().isBlank()) {
                line.setLpn("LPN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
            }

            if (line.getStagingLocationCode() == null || line.getStagingLocationCode().isBlank()) {
                line.setStagingLocationCode("STAGE-IN-01");
            }

            // Determine customer-specific disposition: QC_HOLD vs READY_FOR_PUTAWAY vs DAMAGED_HOLD
            if (good > 0.0 && line.isQcRequired()) {
                line.setDispositionStatus("QC_HOLD");
                anyQcHold = true;
            } else if (good > 0.0) {
                line.setDispositionStatus("READY_FOR_PUTAWAY");
            } else {
                line.setDispositionStatus("DAMAGED_HOLD");
            }

            // Reconcile received quantities against ASN and/or PO
            if ("ASN_RECEIPT".equals(receiptType)) {
                asnService.recordAsnLineReceipt(req.getAsnNumber(), line.getSkuCode(), good, damaged);
            } else if ("PO_DIRECT_RECEIPT".equals(receiptType) && good > 0.0) {
                purchaseOrderService.recordLineReceipt(req.getPoNumber(), line.getSkuCode(), good);
            }
        }

        GoodsReceipt grn = new GoodsReceipt();
        grn.setTenantId(tenantId);
        grn.setWarehouseId(warehouseId);
        grn.setGrnNumber(req.getGrnNumber());
        grn.setReceiptType(receiptType);
        grn.setAsnNumber(req.getAsnNumber());
        grn.setPoNumber(resolvedPo);
        grn.setAppointmentNumber(req.getAppointmentNumber());
        grn.setGateEntryNumber(req.getGateEntryNumber());
        grn.setDockDoorCode(req.getDockDoorCode());
        grn.setSupplierCode(resolvedSupplier);
        grn.setOwnerCustomerCode(req.getOwnerCustomerCode());
        grn.setReceivedByOperatorId(req.getOperatorId());
        grn.setReceivedAt(Instant.now());
        grn.setStatus(anyQcHold ? "QC_PENDING" : "READY_FOR_PUTAWAY");
        grn.setLines(req.getLines());
        grn.setCustomAttributes(req.getCustomAttributes());

        GoodsReceipt saved = grnRepository.save(grn);

        // 1. Emit ITEM_RECEIVED for Inventory Ledger Service (Module 10) & 3PL Billing (Module 28)
        outboxPublisher.recordEvent(
                tenantId,
                "GoodsReceipt",
                saved.getId(),
                "ITEM_RECEIVED",
                INBOUND_TOPIC,
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "grnNumber", saved.getGrnNumber(),
                        "receiptType", saved.getReceiptType(),
                        "asnNumber", String.valueOf(saved.getAsnNumber()),
                        "poNumber", String.valueOf(saved.getPoNumber()),
                        "status", saved.getStatus(),
                        "lineCount", saved.getLines().size()
                )
        );

        // 2. Emit per-LPN routing events for Module 07 (Quality Control) or Module 09 (Directed Putaway)
        for (GoodsReceiptLine line : saved.getLines()) {
            String routingEventType = "QC_HOLD".equals(line.getDispositionStatus())
                    ? "RECEIPT_QC_REQUIRED"
                    : "PUTAWAY_ELIGIBLE";

            outboxPublisher.recordEvent(
                    tenantId,
                    "GoodsReceiptLine",
                    saved.getGrnNumber() + ":" + line.getLpn(),
                    routingEventType,
                    INBOUND_TOPIC,
                    Map.ofEntries(
                            Map.entry("tenantId", tenantId),
                            Map.entry("warehouseId", warehouseId),
                            Map.entry("grnNumber", saved.getGrnNumber()),
                            Map.entry("lpn", line.getLpn()),
                            Map.entry("skuCode", line.getSkuCode()),
                            Map.entry("uom", line.getUom()),
                            Map.entry("goodQty", line.getGoodQty()),
                            Map.entry("damagedQty", line.getDamagedQty() != null ? line.getDamagedQty() : 0.0),
                            Map.entry("lotNumber", String.valueOf(line.getLotNumber())),
                            Map.entry("stagingLocationCode", line.getStagingLocationCode()),
                            Map.entry("dispositionStatus", line.getDispositionStatus())
                    )
            );
        }

        return saved;
    }

    /**
     * Hook invoked by Module 07 (Quality Control) when an LPN passes or fails QC inspection.
     */
    @Transactional
    public GoodsReceipt updateLpnDisposition(String grnNumber, String lpn, String newDisposition) {
        GoodsReceipt grn = getByGrnNumber(grnNumber);
        GoodsReceiptLine target = grn.getLines().stream()
                .filter(l -> lpn.equalsIgnoreCase(l.getLpn()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("LPN " + lpn + " not found on GRN " + grnNumber));

        target.setDispositionStatus(newDisposition.toUpperCase());

        boolean stillHasQc = grn.getLines().stream()
                .anyMatch(l -> "QC_HOLD".equals(l.getDispositionStatus()));
        if (!stillHasQc) {
            grn.setStatus("READY_FOR_PUTAWAY");
        }
        return grnRepository.save(grn);
    }

    public GoodsReceipt getByGrnNumber(String grnNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return grnRepository.findByTenantIdAndWarehouseIdAndGrnNumber(tenantId, warehouseId, grnNumber)
                .orElseThrow(() -> new IllegalArgumentException("GRN not found: " + grnNumber));
    }

    public List<GoodsReceipt> listGoodsReceipts(String status, String asnNumber, String poNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return grnRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        if (asnNumber != null && !asnNumber.isBlank()) {
            return grnRepository.findByTenantIdAndWarehouseIdAndAsnNumber(tenantId, warehouseId, asnNumber);
        }
        if (poNumber != null && !poNumber.isBlank()) {
            return grnRepository.findByTenantIdAndWarehouseIdAndPoNumber(tenantId, warehouseId, poNumber);
        }
        return grnRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    private void validateReceiptReferences(String receiptType, ReceiveGoodsRequest req) {
        if ("ASN_RECEIPT".equals(receiptType) && (req.getAsnNumber() == null || req.getAsnNumber().isBlank())) {
            throw new IllegalArgumentException("asnNumber is required when receiptType is ASN_RECEIPT");
        }
        if ("PO_DIRECT_RECEIPT".equals(receiptType) && (req.getPoNumber() == null || req.getPoNumber().isBlank())) {
            throw new IllegalArgumentException("poNumber is required when receiptType is PO_DIRECT_RECEIPT");
        }
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }
}