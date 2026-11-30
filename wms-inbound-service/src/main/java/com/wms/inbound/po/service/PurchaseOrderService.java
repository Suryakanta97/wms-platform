package com.wms.inbound.po.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.inbound.po.dto.PoApprovalRequest;
import com.wms.inbound.po.dto.PoCancelRequest;
import com.wms.inbound.po.model.PurchaseOrder;
import com.wms.inbound.po.model.PurchaseOrderLine;
import com.wms.inbound.po.repository.PurchaseOrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class PurchaseOrderService {

    private static final String INBOUND_TOPIC = "wms.inbound.events";

    private final PurchaseOrderRepository poRepository;
    private final OutboxPublisher outboxPublisher;

    @Transactional
    public PurchaseOrder createPurchaseOrder(PurchaseOrder po, boolean autoApprove) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(po.getWarehouseId());

        poRepository.findByTenantIdAndWarehouseIdAndPoNumber(tenantId, warehouseId, po.getPoNumber())
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("PO already exists: " + po.getPoNumber());
                });

        po.setTenantId(tenantId);
        po.setWarehouseId(warehouseId);

        double total = 0.0;
        for (PurchaseOrderLine line : po.getLines()) {
            line.setReceivedQty(0.0);
            line.setLineStatus("OPEN");
            if (line.getOverDeliveryTolerancePct() == null) {
                line.setOverDeliveryTolerancePct(0.0);
            }
            if (line.getUnderDeliveryTolerancePct() == null) {
                line.setUnderDeliveryTolerancePct(0.0);
            }
            if (line.getUnitPrice() != null) {
                total += line.getOrderedQty() * line.getUnitPrice();
            }
        }
        po.setTotalAmount(total);

        if (autoApprove) {
            po.setStatus("APPROVED");
            po.setApprovedBy("SYSTEM_AUTO_APPROVE");
            po.setApprovedAt(Instant.now());
        } else {
            po.setStatus("PENDING_APPROVAL");
        }

        PurchaseOrder saved = poRepository.save(po);

        String eventType = autoApprove ? "PO_APPROVED" : "PO_CREATED";
        outboxPublisher.recordEvent(
                tenantId,
                "PurchaseOrder",
                saved.getId(),
                eventType,
                INBOUND_TOPIC,
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "poNumber", saved.getPoNumber(),
                        "supplierCode", saved.getSupplierCode(),
                        "status", saved.getStatus()
                )
        );
        return saved;
    }

    @Transactional
    public PurchaseOrder approvePurchaseOrder(String poNumber, PoApprovalRequest request) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(null);

        PurchaseOrder po = getPurchaseOrder(poNumber);
        if (!"DRAFT".equals(po.getStatus()) && !"PENDING_APPROVAL".equals(po.getStatus())) {
            throw new IllegalStateException("Cannot approve PO in status: " + po.getStatus());
        }

        po.setStatus("APPROVED");
        po.setApprovedBy(request.getApproverId());
        po.setApprovedAt(Instant.now());
        PurchaseOrder saved = poRepository.save(po);

        outboxPublisher.recordEvent(
                tenantId,
                "PurchaseOrder",
                saved.getId(),
                "PO_APPROVED",
                INBOUND_TOPIC,
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "poNumber", saved.getPoNumber(),
                        "approvedBy", request.getApproverId()
                )
        );
        return saved;
    }

    @Transactional
    public PurchaseOrder cancelPurchaseOrder(String poNumber, PoCancelRequest request) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(null);

        PurchaseOrder po = getPurchaseOrder(poNumber);
        if ("PARTIALLY_RECEIVED".equals(po.getStatus()) || "CLOSED".equals(po.getStatus())) {
            throw new IllegalStateException("Cannot cancel PO once goods have been received. Current status: " + po.getStatus());
        }

        po.setStatus("CANCELLED");
        po.setCancelReason(request.getReason());
        po.getLines().forEach(line -> line.setLineStatus("CANCELLED"));
        PurchaseOrder saved = poRepository.save(po);

        outboxPublisher.recordEvent(
                tenantId,
                "PurchaseOrder",
                saved.getId(),
                "PO_CANCELLED",
                INBOUND_TOPIC,
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "poNumber", saved.getPoNumber(),
                        "cancelledBy", request.getCancelledBy(),
                        "reason", request.getReason()
                )
        );
        return saved;
    }

    /**
     * Called by Module 06 (Receiving) to validate tolerance and increment received quantities against a PO line.
     */
    @Transactional
    public PurchaseOrder recordLineReceipt(String poNumber, String skuCode, double qtyReceived) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(null);

        PurchaseOrder po = getPurchaseOrder(poNumber);
        if (!"APPROVED".equals(po.getStatus()) && !"PARTIALLY_RECEIVED".equals(po.getStatus())) {
            throw new IllegalStateException("PO is not open for receiving. Status: " + po.getStatus());
        }

        PurchaseOrderLine targetLine = po.getLines().stream()
                .filter(l -> skuCode.equalsIgnoreCase(l.getSkuCode()) && !"FULLY_RECEIVED".equals(l.getLineStatus()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No open PO line found for SKU: " + skuCode));

        double newReceivedQty = (targetLine.getReceivedQty() != null ? targetLine.getReceivedQty() : 0.0) + qtyReceived;
        double tolerancePct = targetLine.getOverDeliveryTolerancePct() != null ? targetLine.getOverDeliveryTolerancePct() : 0.0;
        double maxAllowedQty = targetLine.getOrderedQty() * (1.0 + (tolerancePct / 100.0));

        if (newReceivedQty > maxAllowedQty) {
            throw new IllegalStateException(String.format(
                    "Over-delivery blocked for SKU %s: attempted %.2f > max allowed %.2f (tolerance %.1f%%)",
                    skuCode, newReceivedQty, maxAllowedQty, tolerancePct
            ));
        }

        targetLine.setReceivedQty(newReceivedQty);
        double minFulfilledQty = targetLine.getOrderedQty() * (1.0 - (targetLine.getUnderDeliveryTolerancePct() / 100.0));
        targetLine.setLineStatus(newReceivedQty >= minFulfilledQty ? "FULLY_RECEIVED" : "PARTIALLY_RECEIVED");

        boolean allLinesClosed = po.getLines().stream()
                .allMatch(l -> "FULLY_RECEIVED".equals(l.getLineStatus()) || "CANCELLED".equals(l.getLineStatus()));
        po.setStatus(allLinesClosed ? "CLOSED" : "PARTIALLY_RECEIVED");

        PurchaseOrder saved = poRepository.save(po);

        outboxPublisher.recordEvent(
                tenantId,
                "PurchaseOrder",
                saved.getId(),
                allLinesClosed ? "PO_CLOSED" : "PO_RECEIPT_UPDATED",
                INBOUND_TOPIC,
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "poNumber", saved.getPoNumber(),
                        "skuCode", skuCode,
                        "receivedQty", newReceivedQty,
                        "poStatus", saved.getStatus()
                )
        );
        return saved;
    }

    public PurchaseOrder getPurchaseOrder(String poNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(null);
        return poRepository.findByTenantIdAndWarehouseIdAndPoNumber(tenantId, warehouseId, poNumber)
                .orElseThrow(() -> new IllegalArgumentException("PO not found: " + poNumber));
    }

    public List<PurchaseOrder> listPurchaseOrders(String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(null);
        if (status != null && !status.isBlank()) {
            return poRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        return poRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    private String requireWarehouseId(String payloadWh) {
        String wh = (payloadWh != null && !payloadWh.isBlank()) ? payloadWh : TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header or warehouseId field is required");
        }
        return wh;
    }
}