package com.wms.inbound.returns.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.inbound.qc.dto.CreateInspectionRequest;
import com.wms.inbound.qc.model.QualityInspection;
import com.wms.inbound.qc.service.QualityControlService;
import com.wms.inbound.returns.dto.CreateRmaRequest;
import com.wms.inbound.returns.dto.ReceiveReturnRequest;
import com.wms.inbound.returns.dto.ReceiveReturnRequest.ReceivedReturnLineInput;
import com.wms.inbound.returns.dto.ReturnDispositionRequest;
import com.wms.inbound.returns.dto.ReturnDispositionRequest.LineDispositionDecision;
import com.wms.inbound.returns.model.ReturnAuthorization;
import com.wms.inbound.returns.model.ReturnLineItem;
import com.wms.inbound.returns.repository.ReturnAuthorizationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ReturnsManagementService {

    private static final String INBOUND_TOPIC = "wms.inbound.events";

    private final ReturnAuthorizationRepository rmaRepository;
    private final QualityControlService qualityControlService;
    private final OutboxPublisher outboxPublisher;

    @Transactional
    public ReturnAuthorization createRma(CreateRmaRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String rmaNumber = (req.getRmaNumber() != null && !req.getRmaNumber().isBlank())
                ? req.getRmaNumber().trim()
                : "RMA-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        rmaRepository.findByTenantIdAndWarehouseIdAndRmaNumber(tenantId, warehouseId, rmaNumber)
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("RMA already exists: " + rmaNumber);
                });

        Set<Integer> seenLines = new HashSet<>();
        double totalAuthQty = 0.0;
        double totalGrossRefund = 0.0;

        for (ReturnLineItem line : req.getLines()) {
            if (!seenLines.add(line.getLineNumber())) {
                throw new IllegalArgumentException("Duplicate lineNumber " + line.getLineNumber() + " on RMA " + rmaNumber);
            }
            line.setReceivedQty(0.0);
            line.setRestockQty(0.0);
            line.setRefurbishOrHoldQty(0.0);
            line.setScrapQty(0.0);
            line.setVendorReturnQty(0.0);
            line.setRestockingFeeAmount(0.0);
            line.setNetCreditAmount(0.0);
            line.setLineStatus("AUTHORIZED");

            totalAuthQty += line.getAuthorizedQty();
            if (line.getUnitRefundAmount() != null) {
                totalGrossRefund += line.getAuthorizedQty() * line.getUnitRefundAmount();
            }
        }

        ReturnAuthorization rma = new ReturnAuthorization();
        rma.setTenantId(tenantId);
        rma.setWarehouseId(warehouseId);
        rma.setRmaNumber(rmaNumber);
        rma.setReturnType(req.getReturnType() != null ? req.getReturnType().trim().toUpperCase() : "CUSTOMER_RMA");
        rma.setOriginalOrderNumber(req.getOriginalOrderNumber());
        rma.setOriginalShipmentNumber(req.getOriginalShipmentNumber());
        rma.setOriginalTrackingNumber(req.getOriginalTrackingNumber());
        rma.setCustomerCode(req.getCustomerCode().trim());
        rma.setCustomerName(req.getCustomerName());
        rma.setOwnerCustomerCode(req.getOwnerCustomerCode());
        rma.setReturnCarrierCode(req.getReturnCarrierCode());
        rma.setReturnTrackingNumber(req.getReturnTrackingNumber());
        rma.setReturnsDockLocationCode(
                req.getReturnsDockLocationCode() != null && !req.getReturnsDockLocationCode().isBlank()
                        ? req.getReturnsDockLocationCode().trim()
                        : "STAGE-RMA-01"
        );
        rma.setTotalAuthorizedQty(Math.round(totalAuthQty * 1000.0) / 1000.0);
        rma.setTotalGrossRefundAmount(Math.round(totalGrossRefund * 100.0) / 100.0);
        rma.setCurrency(req.getCurrency() != null ? req.getCurrency() : "INR");
        rma.setStatus("AUTHORIZED");
        rma.setLines(req.getLines());
        rma.setCustomAttributes(req.getCustomAttributes());

        ReturnAuthorization saved = rmaRepository.save(rma);

        outboxPublisher.recordEvent(
                tenantId,
                "ReturnAuthorization",
                saved.getId(),
                "RMA_CREATED",
                INBOUND_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("rmaNumber", saved.getRmaNumber()),
                        Map.entry("returnType", saved.getReturnType()),
                        Map.entry("customerCode", saved.getCustomerCode()),
                        Map.entry("originalOrderNumber", safeStr(saved.getOriginalOrderNumber(), "")),
                        Map.entry("totalAuthorizedQty", saved.getTotalAuthorizedQty())
                )
        );
        return saved;
    }

    /**
     * Records physical arrival of returned goods at the returns dock and assigns LPN labels.
     */
    @Transactional
    public ReturnAuthorization receiveReturnAtDock(String rmaNumber, ReceiveReturnRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        ReturnAuthorization rma = getByRmaNumber(rmaNumber);
        if ("DISPOSITIONED".equals(rma.getStatus()) || "CLOSED".equals(rma.getStatus()) || "CANCELLED".equals(rma.getStatus())) {
            throw new IllegalStateException("Cannot receive goods against RMA in status: " + rma.getStatus());
        }

        if (req.getReturnsDockLocationCode() != null && !req.getReturnsDockLocationCode().isBlank()) {
            rma.setReturnsDockLocationCode(req.getReturnsDockLocationCode().trim());
        }
        if (req.getReturnTrackingNumber() != null && !req.getReturnTrackingNumber().isBlank()) {
            rma.setReturnTrackingNumber(req.getReturnTrackingNumber().trim());
        }

        Instant now = Instant.now();
        for (ReceivedReturnLineInput input : req.getLines()) {
            ReturnLineItem line = rma.getLines().stream()
                    .filter(l -> l.getLineNumber().equals(input.getLineNumber()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Line " + input.getLineNumber() + " not found on RMA " + rmaNumber));

            double updatedReceived = (line.getReceivedQty() != null ? line.getReceivedQty() : 0.0) + input.getReceivedQty();
            if (updatedReceived > line.getAuthorizedQty() + 0.001) {
                throw new IllegalArgumentException(String.format(
                        "Over-receipt blocked on RMA %s line %d: total received %.2f exceeds authorized %.2f",
                        rmaNumber, line.getLineNumber(), updatedReceived, line.getAuthorizedQty()
                ));
            }

            String lpn = (input.getReturnLpn() != null && !input.getReturnLpn().isBlank())
                    ? input.getReturnLpn().trim()
                    : (line.getAssignedReturnLpn() != null
                    ? line.getAssignedReturnLpn()
                    : "LPN-RMA-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());

            line.setReceivedQty(Math.round(updatedReceived * 1000.0) / 1000.0);
            line.setAssignedReturnLpn(lpn);
            if (input.getLotNumber() != null && !input.getLotNumber().isBlank()) {
                line.setLotNumber(input.getLotNumber().trim());
            }
            if (input.getSerialNumbers() != null && !input.getSerialNumbers().isEmpty()) {
                line.setSerialNumbers(input.getSerialNumbers());
            }
            line.setLineStatus("RECEIVED");
            line.setReceivedAt(now);
        }

        double totalReceived = rma.getLines().stream()
                .mapToDouble(l -> l.getReceivedQty() != null ? l.getReceivedQty() : 0.0)
                .sum();
        rma.setTotalReceivedQty(Math.round(totalReceived * 1000.0) / 1000.0);
        rma.setReceivedByOperatorId(req.getOperatorId());
        if (rma.getReceivedAt() == null) {
            rma.setReceivedAt(now);
        }

        boolean allLinesFullyReceived = rma.getLines().stream()
                .allMatch(l -> (l.getReceivedQty() != null ? l.getReceivedQty() : 0.0) + 0.001 >= l.getAuthorizedQty());
        rma.setStatus(allLinesFullyReceived ? "RECEIVED" : "PARTIALLY_RECEIVED");

        ReturnAuthorization saved = rmaRepository.save(rma);

        outboxPublisher.recordEvent(
                tenantId,
                "ReturnAuthorization",
                saved.getId(),
                "RMA_RECEIVED",
                INBOUND_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("rmaNumber", saved.getRmaNumber()),
                        Map.entry("customerCode", saved.getCustomerCode()),
                        Map.entry("returnsDockLocationCode", saved.getReturnsDockLocationCode()),
                        Map.entry("totalReceivedQty", saved.getTotalReceivedQty()),
                        Map.entry("status", saved.getStatus()),
                        Map.entry("receivedBy", req.getOperatorId())
                )
        );
        return saved;
    }

    /**
     * Records inspector grading and disposition split per return line:
     * - restockQty -> emits PUTAWAY_ELIGIBLE (routes to Module 09 Directed Putaway & Module 10 Available Stock)
     * - refurbishOrHoldQty -> emits RECEIPT_QC_REQUIRED (books Blocked Stock in Module 10 & optional Module 07 QC)
     * - scrapQty / vendorReturnQty -> records write-off / RTV claims and computes net customer credit
     */
    @Transactional
    public ReturnAuthorization recordInspectionAndDisposition(String rmaNumber, ReturnDispositionRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        ReturnAuthorization rma = getByRmaNumber(rmaNumber);
        if ("AUTHORIZED".equals(rma.getStatus()) || "CLOSED".equals(rma.getStatus()) || "CANCELLED".equals(rma.getStatus())) {
            throw new IllegalStateException("Cannot disposition RMA in status: " + rma.getStatus());
        }

        Instant now = Instant.now();

        for (LineDispositionDecision dec : req.getDecisions()) {
            ReturnLineItem line = rma.getLines().stream()
                    .filter(l -> l.getLineNumber().equals(dec.getLineNumber()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Line " + dec.getLineNumber() + " not found on RMA " + rmaNumber));

            if ("DISPOSITIONED".equals(line.getLineStatus())) {
                throw new IllegalStateException("Line " + line.getLineNumber() + " is already DISPOSITIONED");
            }
            if (line.getReceivedQty() == null || line.getReceivedQty() <= 0.0) {
                throw new IllegalStateException("Line " + line.getLineNumber() + " must be received before disposition");
            }

            double sumDisposition = dec.getRestockQty() + dec.getRefurbishOrHoldQty()
                    + dec.getScrapQty() + dec.getVendorReturnQty();
            if (Math.abs(sumDisposition - line.getReceivedQty()) > 0.001) {
                throw new IllegalArgumentException(String.format(
                        "Disposition quantities (%.2f) on line %d must equal receivedQty (%.2f)",
                        sumDisposition, line.getLineNumber(), line.getReceivedQty()
                ));
            }

            line.setConditionGrade(dec.getConditionGrade().trim().toUpperCase());
            line.setRestockQty(dec.getRestockQty());
            line.setRefurbishOrHoldQty(dec.getRefurbishOrHoldQty());
            line.setScrapQty(dec.getScrapQty());
            line.setVendorReturnQty(dec.getVendorReturnQty());
            line.setInspectorRemarks(dec.getRemarks());
            line.setLineStatus("DISPOSITIONED");
            line.setDispositionedAt(now);

            // Calculate line refund & restocking fee
            double unitRefund = line.getUnitRefundAmount() != null ? line.getUnitRefundAmount() : 0.0;
            double grossLineCredit = line.getReceivedQty() * unitRefund;
            double feePct = dec.getRestockingFeePercent() != null ? dec.getRestockingFeePercent() : 0.0;
            double feeAmount = Math.round(grossLineCredit * (feePct / 100.0) * 100.0) / 100.0;
            double netLineCredit = Math.max(0.0, Math.round((grossLineCredit - feeAmount) * 100.0) / 100.0);

            line.setRestockingFeeAmount(feeAmount);
            line.setNetCreditAmount(netLineCredit);

            String baseLpn = line.getAssignedReturnLpn() != null
                    ? line.getAssignedReturnLpn()
                    : "LPN-RMA-" + rma.getRmaNumber() + "-L" + line.getLineNumber();

            // 1. Restockable items -> emit PUTAWAY_ELIGIBLE for Module 09 (Putaway) & Module 10 (Inventory)
            if (dec.getRestockQty() > 0.0) {
                String restockLpn = (dec.getRefurbishOrHoldQty() > 0.0) ? baseLpn + "-RST" : baseLpn;
                outboxPublisher.recordEvent(
                        tenantId,
                        "ReturnLineItem",
                        rma.getId() + ":L" + line.getLineNumber() + ":RESTOCK",
                        "PUTAWAY_ELIGIBLE",
                        INBOUND_TOPIC,
                        Map.ofEntries(
                                Map.entry("tenantId", tenantId),
                                Map.entry("warehouseId", warehouseId),
                                Map.entry("sourceDocument", rma.getRmaNumber()),
                                Map.entry("lpn", restockLpn),
                                Map.entry("skuCode", line.getSkuCode()),
                                Map.entry("uom", line.getUom()),
                                Map.entry("goodQty", dec.getRestockQty()),
                                Map.entry("lotNumber", safeStr(line.getLotNumber(), "NONE")),
                                Map.entry("stagingLocationCode", rma.getReturnsDockLocationCode()),
                                Map.entry("dispositionStatus", "READY_FOR_PUTAWAY")
                        )
                );
            }

            // 2. Quarantine / Refurbish items -> emit RECEIPT_QC_REQUIRED & optional Module 07 QC Inspection
            if (dec.getRefurbishOrHoldQty() > 0.0) {
                String holdLpn = (dec.getRestockQty() > 0.0) ? baseLpn + "-HLD" : baseLpn;
                outboxPublisher.recordEvent(
                        tenantId,
                        "ReturnLineItem",
                        rma.getId() + ":L" + line.getLineNumber() + ":HOLD",
                        "RECEIPT_QC_REQUIRED",
                        INBOUND_TOPIC,
                        Map.ofEntries(
                                Map.entry("tenantId", tenantId),
                                Map.entry("warehouseId", warehouseId),
                                Map.entry("sourceDocument", rma.getRmaNumber()),
                                Map.entry("lpn", holdLpn),
                                Map.entry("skuCode", line.getSkuCode()),
                                Map.entry("uom", line.getUom()),
                                Map.entry("goodQty", dec.getRefurbishOrHoldQty()),
                                Map.entry("lotNumber", safeStr(line.getLotNumber(), "NONE")),
                                Map.entry("stagingLocationCode", rma.getReturnsDockLocationCode()),
                                Map.entry("dispositionStatus", "QC_HOLD")
                        )
                );

                if (dec.isCreateDeepQcInspection()) {
                    CreateInspectionRequest qcReq = new CreateInspectionRequest();
                    qcReq.setInspectionNumber("QC-RMA-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase());
                    qcReq.setInspectionType("RMA_RETURN");
                    qcReq.setLpn(holdLpn);
                    qcReq.setSkuCode(line.getSkuCode());
                    qcReq.setUom(line.getUom());
                    qcReq.setLotNumber(line.getLotNumber());
                    qcReq.setTotalLotQty(dec.getRefurbishOrHoldQty());
                    qcReq.setSamplingPercent(100.0);
                    qcReq.setCurrentLocationCode(rma.getReturnsDockLocationCode());
                    qcReq.setOwnerCustomerCode(rma.getOwnerCustomerCode());
                    qcReq.setRemarks("Escalated from RMA " + rma.getRmaNumber() + ": " + safeStr(dec.getRemarks(), ""));

                    QualityInspection createdQc = qualityControlService.createInspection(qcReq);
                    line.setQcInspectionNumber(createdQc.getInspectionNumber());
                }
            }
        }

        recalculateRmaTotals(rma);
        rma.setInspectedByOperatorId(req.getInspectorId());
        rma.setDispositionedAt(now);

        boolean allDispositioned = rma.getLines().stream()
                .allMatch(l -> "DISPOSITIONED".equals(l.getLineStatus()));
        if (allDispositioned) {
            rma.setStatus("DISPOSITIONED");
        }

        ReturnAuthorization saved = rmaRepository.save(rma);

        outboxPublisher.recordEvent(
                tenantId,
                "ReturnAuthorization",
                saved.getId(),
                "RMA_DISPOSITION_COMPLETED",
                INBOUND_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("rmaNumber", saved.getRmaNumber()),
                        Map.entry("customerCode", saved.getCustomerCode()),
                        Map.entry("totalRestockedQty", saved.getTotalRestockedQty()),
                        Map.entry("totalQuarantinedQty", saved.getTotalQuarantinedQty()),
                        Map.entry("totalScrappedQty", saved.getTotalScrappedQty()),
                        Map.entry("totalVendorReturnQty", saved.getTotalVendorReturnQty()),
                        Map.entry("totalNetCreditAmount", saved.getTotalNetCreditAmount()),
                        Map.entry("status", saved.getStatus()),
                        Map.entry("inspectedBy", req.getInspectorId())
                )
        );
        return saved;
    }

    /**
     * Approves customer credit memo and closes the RMA.
     */
    @Transactional
    public ReturnAuthorization approveCreditAndClose(String rmaNumber, String supervisorId, String creditMemoReference) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        ReturnAuthorization rma = getByRmaNumber(rmaNumber);
        if (!"DISPOSITIONED".equals(rma.getStatus())) {
            throw new IllegalStateException("RMA must be DISPOSITIONED before approving credit memo. Current: " + rma.getStatus());
        }

        String cmRef = (creditMemoReference != null && !creditMemoReference.isBlank())
                ? creditMemoReference.trim()
                : "CM-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        rma.setCreditMemoApproved(true);
        rma.setCreditMemoReference(cmRef);
        rma.setClosedAt(Instant.now());
        rma.setStatus("CLOSED");

        ReturnAuthorization saved = rmaRepository.save(rma);

        outboxPublisher.recordEvent(
                tenantId,
                "ReturnAuthorization",
                saved.getId(),
                "RMA_CREDIT_APPROVED",
                INBOUND_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("rmaNumber", saved.getRmaNumber()),
                        Map.entry("customerCode", saved.getCustomerCode()),
                        Map.entry("creditMemoReference", cmRef),
                        Map.entry("totalNetCreditAmount", saved.getTotalNetCreditAmount()),
                        Map.entry("approvedBy", supervisorId)
                )
        );
        return saved;
    }

    @Transactional
    public ReturnAuthorization cancelRma(String rmaNumber, String reason) {
        ReturnAuthorization rma = getByRmaNumber(rmaNumber);
        if ("DISPOSITIONED".equals(rma.getStatus()) || "CLOSED".equals(rma.getStatus())) {
            throw new IllegalStateException("Cannot cancel RMA in status: " + rma.getStatus());
        }
        rma.setStatus("CANCELLED");
        rma.setCancelReason(reason != null && !reason.isBlank() ? reason : "Cancelled");
        return rmaRepository.save(rma);
    }

    public ReturnAuthorization getByRmaNumber(String rmaNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return rmaRepository.findByTenantIdAndWarehouseIdAndRmaNumber(tenantId, warehouseId, rmaNumber)
                .orElseThrow(() -> new IllegalArgumentException("RMA not found: " + rmaNumber));
    }

    public List<ReturnAuthorization> listRmas(String status, String customerCode, String originalOrderNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return rmaRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        if (customerCode != null && !customerCode.isBlank()) {
            return rmaRepository.findByTenantIdAndWarehouseIdAndCustomerCode(tenantId, warehouseId, customerCode);
        }
        if (originalOrderNumber != null && !originalOrderNumber.isBlank()) {
            return rmaRepository.findByTenantIdAndWarehouseIdAndOriginalOrderNumber(
                    tenantId, warehouseId, originalOrderNumber);
        }
        return rmaRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    // --- Helpers ---

    private void recalculateRmaTotals(ReturnAuthorization rma) {
        double restocked = rma.getLines().stream().mapToDouble(l -> l.getRestockQty() != null ? l.getRestockQty() : 0.0).sum();
        double quarantined = rma.getLines().stream().mapToDouble(l -> l.getRefurbishOrHoldQty() != null ? l.getRefurbishOrHoldQty() : 0.0).sum();
        double scrapped = rma.getLines().stream().mapToDouble(l -> l.getScrapQty() != null ? l.getScrapQty() : 0.0).sum();
        double rtv = rma.getLines().stream().mapToDouble(l -> l.getVendorReturnQty() != null ? l.getVendorReturnQty() : 0.0).sum();
        double totalFees = rma.getLines().stream().mapToDouble(l -> l.getRestockingFeeAmount() != null ? l.getRestockingFeeAmount() : 0.0).sum();
        double totalNetCredit = rma.getLines().stream().mapToDouble(l -> l.getNetCreditAmount() != null ? l.getNetCreditAmount() : 0.0).sum();

        rma.setTotalRestockedQty(Math.round(restocked * 1000.0) / 1000.0);
        rma.setTotalQuarantinedQty(Math.round(quarantined * 1000.0) / 1000.0);
        rma.setTotalScrappedQty(Math.round(scrapped * 1000.0) / 1000.0);
        rma.setTotalVendorReturnQty(Math.round(rtv * 1000.0) / 1000.0);
        rma.setTotalRestockingFee(Math.round(totalFees * 100.0) / 100.0);
        rma.setTotalNetCreditAmount(Math.round(totalNetCredit * 100.0) / 100.0);
    }

    private String safeStr(String val, String fallback) {
        return (val != null && !val.isBlank() && !"null".equalsIgnoreCase(val)) ? val.trim() : fallback;
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }
}