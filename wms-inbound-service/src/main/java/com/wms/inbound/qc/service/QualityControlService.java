package com.wms.inbound.qc.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.inbound.qc.dto.CreateInspectionRequest;
import com.wms.inbound.qc.dto.QcDecisionRequest;
import com.wms.inbound.qc.model.QualityInspection;
import com.wms.inbound.qc.repository.QualityInspectionRepository;
import com.wms.inbound.receiving.model.GoodsReceipt;
import com.wms.inbound.receiving.model.GoodsReceiptLine;
import com.wms.inbound.receiving.service.ReceivingService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class QualityControlService {

    private static final String INBOUND_TOPIC = "wms.inbound.events";
    private static final List<String> OPEN_QC_STATUSES = List.of("PENDING", "IN_PROGRESS", "ON_HOLD");

    private final QualityInspectionRepository qcRepository;
    private final ReceivingService receivingService;
    private final OutboxPublisher outboxPublisher;

    @Transactional
    public QualityInspection createInspection(CreateInspectionRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        qcRepository.findByTenantIdAndWarehouseIdAndInspectionNumber(
                        tenantId, warehouseId, req.getInspectionNumber())
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("QC Inspection already exists: " + req.getInspectionNumber());
                });

        qcRepository.findFirstByTenantIdAndWarehouseIdAndLpnAndStatusIn(
                        tenantId, warehouseId, req.getLpn(), OPEN_QC_STATUSES)
                .ifPresent(open -> {
                    throw new IllegalStateException(
                            "LPN " + req.getLpn() + " already has an open QC inspection: " + open.getInspectionNumber());
                });

        QualityInspection qc = new QualityInspection();
        qc.setTenantId(tenantId);
        qc.setWarehouseId(warehouseId);
        qc.setInspectionNumber(req.getInspectionNumber());
        qc.setInspectionType(req.getInspectionType() != null ? req.getInspectionType().toUpperCase() : "INBOUND_RECEIPT");
        qc.setLpn(req.getLpn());
        qc.setRemarks(req.getRemarks());
        qc.setCustomAttributes(req.getCustomAttributes());

        if (req.getGrnNumber() != null && !req.getGrnNumber().isBlank()) {
            GoodsReceipt grn = receivingService.getByGrnNumber(req.getGrnNumber());
            GoodsReceiptLine line = grn.getLines().stream()
                    .filter(l -> req.getLpn().equalsIgnoreCase(l.getLpn()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException(
                            "LPN " + req.getLpn() + " not found on GRN " + req.getGrnNumber()));

            if (!"QC_HOLD".equals(line.getDispositionStatus())) {
                receivingService.updateLpnDisposition(req.getGrnNumber(), req.getLpn(), "QC_HOLD");
            }

            qc.setGrnNumber(grn.getGrnNumber());
            qc.setAsnNumber(grn.getAsnNumber());
            qc.setPoNumber(grn.getPoNumber());
            qc.setSupplierCode(grn.getSupplierCode());
            qc.setOwnerCustomerCode(req.getOwnerCustomerCode() != null ? req.getOwnerCustomerCode() : grn.getOwnerCustomerCode());
            qc.setSkuCode(line.getSkuCode());
            qc.setUom(line.getUom());
            qc.setLotNumber(line.getLotNumber());
            qc.setTotalLotQty(line.getGoodQty());
            qc.setCurrentLocationCode(req.getCurrentLocationCode() != null
                    ? req.getCurrentLocationCode()
                    : line.getStagingLocationCode());
        } else {
            if (req.getSkuCode() == null || req.getSkuCode().isBlank() || req.getTotalLotQty() == null) {
                throw new IllegalArgumentException(
                        "skuCode and totalLotQty are required when creating an inspection without a grnNumber");
            }
            qc.setOwnerCustomerCode(req.getOwnerCustomerCode());
            qc.setSkuCode(req.getSkuCode());
            qc.setUom(req.getUom() != null ? req.getUom() : "EACH");
            qc.setLotNumber(req.getLotNumber());
            qc.setTotalLotQty(req.getTotalLotQty());
            qc.setCurrentLocationCode(req.getCurrentLocationCode() != null ? req.getCurrentLocationCode() : "QC-HOLD-01");
        }

        double samplingPct = (req.getSamplingPercent() != null && req.getSamplingPercent() > 0)
                ? Math.min(100.0, req.getSamplingPercent())
                : 100.0;
        double sampleQty = Math.min(qc.getTotalLotQty(), Math.ceil(qc.getTotalLotQty() * (samplingPct / 100.0)));

        qc.setSamplingPercent(samplingPct);
        qc.setSampleSizeQty(sampleQty);
        qc.setAcceptedQty(0.0);
        qc.setRejectedQty(0.0);
        qc.setStatus("PENDING");

        QualityInspection saved = qcRepository.save(qc);

        outboxPublisher.recordEvent(
                tenantId,
                "QualityInspection",
                saved.getId(),
                "QC_INSPECTION_CREATED",
                INBOUND_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("inspectionNumber", saved.getInspectionNumber()),
                        Map.entry("grnNumber", String.valueOf(saved.getGrnNumber())),
                        Map.entry("lpn", saved.getLpn()),
                        Map.entry("skuCode", saved.getSkuCode()),
                        Map.entry("totalLotQty", saved.getTotalLotQty()),
                        Map.entry("sampleSizeQty", saved.getSampleSizeQty())
                )
        );
        return saved;
    }

    @Transactional
    public QualityInspection startInspection(String inspectionNumber, String inspectorId) {
        QualityInspection qc = getByInspectionNumber(inspectionNumber);
        if (!"PENDING".equals(qc.getStatus()) && !"ON_HOLD".equals(qc.getStatus())) {
            throw new IllegalStateException("Cannot start inspection in status: " + qc.getStatus());
        }

        qc.setStatus("IN_PROGRESS");
        qc.setInspectorId(inspectorId);
        if (qc.getStartedAt() == null) {
            qc.setStartedAt(Instant.now());
        }
        return qcRepository.save(qc);
    }

    @Transactional
    public QualityInspection recordDecision(String inspectionNumber, QcDecisionRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        QualityInspection qc = getByInspectionNumber(inspectionNumber);
        if ("PASSED".equals(qc.getStatus()) || "PARTIAL_PASS".equals(qc.getStatus()) || "REJECTED".equals(qc.getStatus())) {
            throw new IllegalStateException("QC Inspection is already finalized with status: " + qc.getStatus());
        }

        String decision = req.getDecision().trim().toUpperCase();
        validateDecisionQuantities(decision, qc.getTotalLotQty(), req.getAcceptedQty(), req.getRejectedQty());

        qc.setInspectorId(req.getInspectorId());
        qc.setInspectedSampleQty(req.getInspectedSampleQty() != null ? req.getInspectedSampleQty() : qc.getSampleSizeQty());
        qc.setAcceptedQty(req.getAcceptedQty());
        qc.setRejectedQty(req.getRejectedQty());
        qc.setCheckParameters(req.getCheckParameters());
        qc.setRejectionReasonCode(req.getRejectionReasonCode());
        qc.setRemarks(req.getRemarks());
        qc.setInspectedAt(Instant.now());
        qc.setStatus(decision);

        if (req.getCustomAttributes() != null) {
            qc.setCustomAttributes(req.getCustomAttributes());
        }

        if (req.getRejectedQty() > 0.0) {
            qc.setQuarantineLocationCode(
                    req.getQuarantineLocationCode() != null && !req.getQuarantineLocationCode().isBlank()
                            ? req.getQuarantineLocationCode()
                            : "ZONE-QUARANTINE-01"
            );
        }

        // Propagate QC outcome back to the Goods Receipt line (Module 06)
        if (qc.getGrnNumber() != null && !qc.getGrnNumber().isBlank()) {
            String grnDisposition = switch (decision) {
                case "PASSED", "PARTIAL_PASS" -> "READY_FOR_PUTAWAY";
                case "REJECTED" -> "QC_REJECTED";
                case "ON_HOLD" -> "QC_HOLD";
                default -> throw new IllegalArgumentException("Unsupported QC decision: " + decision);
            };
            receivingService.updateLpnDisposition(qc.getGrnNumber(), qc.getLpn(), grnDisposition);
        }

        QualityInspection saved = qcRepository.save(qc);

        // 1. Emit QC_COMPLETED for Inventory Service (Module 10) to adjust AVAILABLE vs BLOCKED stock
        outboxPublisher.recordEvent(
                tenantId,
                "QualityInspection",
                saved.getId(),
                "QC_COMPLETED",
                INBOUND_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("inspectionNumber", saved.getInspectionNumber()),
                        Map.entry("grnNumber", String.valueOf(saved.getGrnNumber())),
                        Map.entry("lpn", saved.getLpn()),
                        Map.entry("skuCode", saved.getSkuCode()),
                        Map.entry("lotNumber", String.valueOf(saved.getLotNumber())),
                        Map.entry("decision", saved.getStatus()),
                        Map.entry("acceptedQty", saved.getAcceptedQty()),
                        Map.entry("rejectedQty", saved.getRejectedQty()),
                        Map.entry("quarantineLocationCode", String.valueOf(saved.getQuarantineLocationCode()))
                )
        );

        // 2. If accepted stock > 0, emit PUTAWAY_ELIGIBLE so Module 09 (Putaway) creates a directed task
        if (("PASSED".equals(decision) || "PARTIAL_PASS".equals(decision)) && saved.getAcceptedQty() > 0.0) {
            outboxPublisher.recordEvent(
                    tenantId,
                    "QualityInspection",
                    saved.getId() + ":PUTAWAY",
                    "PUTAWAY_ELIGIBLE",
                    INBOUND_TOPIC,
                    Map.ofEntries(
                            Map.entry("tenantId", tenantId),
                            Map.entry("warehouseId", warehouseId),
                            Map.entry("grnNumber", String.valueOf(saved.getGrnNumber())),
                            Map.entry("inspectionNumber", saved.getInspectionNumber()),
                            Map.entry("lpn", saved.getLpn()),
                            Map.entry("skuCode", saved.getSkuCode()),
                            Map.entry("uom", String.valueOf(saved.getUom())),
                            Map.entry("goodQty", saved.getAcceptedQty()),
                            Map.entry("lotNumber", String.valueOf(saved.getLotNumber())),
                            Map.entry("stagingLocationCode", saved.getCurrentLocationCode()),
                            Map.entry("dispositionStatus", "READY_FOR_PUTAWAY")
                    )
            );
        }

        return saved;
    }

    /**
     * Releases an ON_HOLD inspection directly to PASSED (e.g., after vendor COA approval).
     */
    @Transactional
    public QualityInspection releaseHold(String inspectionNumber, String inspectorId, String remarks) {
        QualityInspection qc = getByInspectionNumber(inspectionNumber);
        if (!"ON_HOLD".equals(qc.getStatus())) {
            throw new IllegalStateException("Only ON_HOLD inspections can be released. Current: " + qc.getStatus());
        }

        QcDecisionRequest releaseReq = new QcDecisionRequest();
        releaseReq.setInspectorId(inspectorId);
        releaseReq.setDecision("PASSED");
        releaseReq.setInspectedSampleQty(qc.getInspectedSampleQty() != null ? qc.getInspectedSampleQty() : qc.getSampleSizeQty());
        releaseReq.setAcceptedQty(qc.getTotalLotQty());
        releaseReq.setRejectedQty(0.0);
        releaseReq.setRemarks(remarks != null ? remarks : "Released from QC hold");
        releaseReq.setCheckParameters(qc.getCheckParameters());

        return recordDecision(inspectionNumber, releaseReq);
    }

    public QualityInspection getByInspectionNumber(String inspectionNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return qcRepository
                .findByTenantIdAndWarehouseIdAndInspectionNumber(tenantId, warehouseId, inspectionNumber)
                .orElseThrow(() -> new IllegalArgumentException("QC Inspection not found: " + inspectionNumber));
    }

    public List<QualityInspection> listInspections(String status, String grnNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return qcRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        if (grnNumber != null && !grnNumber.isBlank()) {
            return qcRepository.findByTenantIdAndWarehouseIdAndGrnNumber(tenantId, warehouseId, grnNumber);
        }
        return qcRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    private void validateDecisionQuantities(String decision, double totalLotQty, double accepted, double rejected) {
        if ("ON_HOLD".equals(decision)) {
            return;
        }
        if (Math.abs((accepted + rejected) - totalLotQty) > 0.001) {
            throw new IllegalArgumentException(String.format(
                    "acceptedQty (%.2f) + rejectedQty (%.2f) must equal totalLotQty (%.2f)",
                    accepted, rejected, totalLotQty
            ));
        }
        if ("PASSED".equals(decision) && rejected > 0.0) {
            throw new IllegalArgumentException("Decision PASSED cannot have rejectedQty > 0; use PARTIAL_PASS instead");
        }
        if ("REJECTED".equals(decision) && accepted > 0.0) {
            throw new IllegalArgumentException("Decision REJECTED cannot have acceptedQty > 0; use PARTIAL_PASS instead");
        }
        if ("PARTIAL_PASS".equals(decision) && (accepted <= 0.0 || rejected <= 0.0)) {
            throw new IllegalArgumentException("Decision PARTIAL_PASS requires both acceptedQty > 0 and rejectedQty > 0");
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