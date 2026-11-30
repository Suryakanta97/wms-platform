package com.wms.inbound.asn.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.inbound.asn.dto.AsnLifecycleRequest;
import com.wms.inbound.asn.model.AdvanceShippingNotice;
import com.wms.inbound.asn.model.AsnLine;
import com.wms.inbound.asn.repository.AdvanceShippingNoticeRepository;
import com.wms.inbound.po.model.PurchaseOrder;
import com.wms.inbound.po.model.PurchaseOrderLine;
import com.wms.inbound.po.service.PurchaseOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class AdvanceShippingNoticeService {

    private static final String INBOUND_TOPIC = "wms.inbound.events";

    private final AdvanceShippingNoticeRepository asnRepository;
    private final PurchaseOrderService purchaseOrderService;
    private final OutboxPublisher outboxPublisher;

    @Transactional
    public AdvanceShippingNotice createAsn(AdvanceShippingNotice asn) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(asn.getWarehouseId());

        asnRepository.findByTenantIdAndWarehouseIdAndAsnNumber(tenantId, warehouseId, asn.getAsnNumber())
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("ASN already exists: " + asn.getAsnNumber());
                });

        asn.setTenantId(tenantId);
        asn.setWarehouseId(warehouseId);

        String type = asn.getAsnType() != null ? asn.getAsnType().toUpperCase() : "PO_LINKED";
        asn.setAsnType(type);

        for (AsnLine line : asn.getLines()) {
            line.setReceivedQty(0.0);
            line.setDamagedQty(0.0);
            line.setLineStatus("EXPECTED");

            String effectivePo = (line.getPoNumber() != null && !line.getPoNumber().isBlank())
                    ? line.getPoNumber()
                    : asn.getPoNumber();

            if ("PO_LINKED".equals(type)) {
                if (effectivePo == null || effectivePo.isBlank()) {
                    throw new IllegalArgumentException(
                            "poNumber is required for PO_LINKED ASN on line " + line.getLineNumber());
                }
                line.setPoNumber(effectivePo);
                validateAgainstPurchaseOrder(effectivePo, line);
            }
        }

        if (asn.getStatus() == null || asn.getStatus().isBlank()) {
            asn.setStatus("CREATED");
        }

        AdvanceShippingNotice saved = asnRepository.save(asn);

        outboxPublisher.recordEvent(
                tenantId,
                "AdvanceShippingNotice",
                saved.getId(),
                "ASN_CREATED",
                INBOUND_TOPIC,
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "asnNumber", saved.getAsnNumber(),
                        "asnType", saved.getAsnType(),
                        "poNumber", String.valueOf(saved.getPoNumber()),
                        "supplierCode", saved.getSupplierCode(),
                        "lineCount", saved.getLines().size()
                )
        );
        return saved;
    }

    @Transactional
    public AdvanceShippingNotice markInTransit(String asnNumber, AsnLifecycleRequest request) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(null);

        AdvanceShippingNotice asn = getByAsnNumber(asnNumber);
        if (!"CREATED".equals(asn.getStatus())) {
            throw new IllegalStateException("Only CREATED ASN can transition to IN_TRANSIT. Current: " + asn.getStatus());
        }

        asn.setStatus("IN_TRANSIT");
        asn.setShippedAt(Instant.now());
        if (request != null) {
            if (request.getCarrierCode() != null) asn.setCarrierCode(request.getCarrierCode());
            if (request.getTrackingNumber() != null) asn.setTrackingNumber(request.getTrackingNumber());
            if (request.getVehicleNumber() != null) asn.setVehicleNumber(request.getVehicleNumber());
            if (request.getContainerOrSealNumber() != null) asn.setContainerOrSealNumber(request.getContainerOrSealNumber());
        }

        AdvanceShippingNotice saved = asnRepository.save(asn);

        outboxPublisher.recordEvent(
                tenantId,
                "AdvanceShippingNotice",
                saved.getId(),
                "ASN_IN_TRANSIT",
                INBOUND_TOPIC,
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "asnNumber", saved.getAsnNumber(),
                        "vehicleNumber", String.valueOf(saved.getVehicleNumber())
                )
        );
        return saved;
    }

    @Transactional
    public AdvanceShippingNotice markArrivedAtGate(String asnNumber, AsnLifecycleRequest request) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(null);

        AdvanceShippingNotice asn = getByAsnNumber(asnNumber);
        if (!"CREATED".equals(asn.getStatus()) && !"IN_TRANSIT".equals(asn.getStatus())) {
            throw new IllegalStateException("ASN cannot be marked arrived from status: " + asn.getStatus());
        }

        asn.setStatus("ARRIVED_AT_GATE");
        asn.setActualArrivalAt(Instant.now());
        if (request != null) {
            if (request.getGateEntryId() != null) asn.setGateEntryId(request.getGateEntryId());
            if (request.getVehicleNumber() != null) asn.setVehicleNumber(request.getVehicleNumber());
        }

        AdvanceShippingNotice saved = asnRepository.save(asn);

        outboxPublisher.recordEvent(
                tenantId,
                "AdvanceShippingNotice",
                saved.getId(),
                "ASN_ARRIVED",
                INBOUND_TOPIC,
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "asnNumber", saved.getAsnNumber(),
                        "gateEntryId", String.valueOf(saved.getGateEntryId())
                )
        );
        return saved;
    }

    @Transactional
    public AdvanceShippingNotice cancelAsn(String asnNumber, AsnLifecycleRequest request) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(null);

        AdvanceShippingNotice asn = getByAsnNumber(asnNumber);
        if ("RECEIVING_IN_PROGRESS".equals(asn.getStatus()) || "RECEIVED".equals(asn.getStatus())) {
            throw new IllegalStateException("Cannot cancel ASN once receiving has started. Status: " + asn.getStatus());
        }

        asn.setStatus("CANCELLED");
        asn.setCancelReason(request != null ? request.getReason() : "Cancelled by user");
        AdvanceShippingNotice saved = asnRepository.save(asn);

        outboxPublisher.recordEvent(
                tenantId,
                "AdvanceShippingNotice",
                saved.getId(),
                "ASN_CANCELLED",
                INBOUND_TOPIC,
                Map.of(
                        "tenantId", tenantId,
                        "warehouseId", warehouseId,
                        "asnNumber", saved.getAsnNumber(),
                        "reason", saved.getCancelReason()
                )
        );
        return saved;
    }

    /**
     * Called by Module 06 (Receiving) when warehouse operators scan and receive material against an ASN.
     */
    @Transactional
    public AdvanceShippingNotice recordAsnLineReceipt(String asnNumber, String skuCode, double goodQty, double damagedQty) {
        AdvanceShippingNotice asn = getByAsnNumber(asnNumber);
        if ("CANCELLED".equals(asn.getStatus()) || "RECEIVED".equals(asn.getStatus())) {
            throw new IllegalStateException("ASN is closed for receiving. Status: " + asn.getStatus());
        }

        AsnLine line = asn.getLines().stream()
                .filter(l -> skuCode.equalsIgnoreCase(l.getSkuCode()) && !"RECEIVED".equals(l.getLineStatus()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No open ASN line for SKU: " + skuCode));

        double updatedGood = (line.getReceivedQty() != null ? line.getReceivedQty() : 0.0) + goodQty;
        double updatedDamaged = (line.getDamagedQty() != null ? line.getDamagedQty() : 0.0) + damagedQty;
        line.setReceivedQty(updatedGood);
        line.setDamagedQty(updatedDamaged);

        if ((updatedGood + updatedDamaged) >= line.getShippedQty()) {
            line.setLineStatus(updatedDamaged > 0 ? "DISCREPANCY" : "RECEIVED");
        } else {
            line.setLineStatus("PARTIALLY_RECEIVED");
        }

        // Propagate good received quantity to the linked Purchase Order
        if (line.getPoNumber() != null && !line.getPoNumber().isBlank() && goodQty > 0) {
            purchaseOrderService.recordLineReceipt(line.getPoNumber(), skuCode, goodQty);
        }

        boolean allDone = asn.getLines().stream()
                .allMatch(l -> "RECEIVED".equals(l.getLineStatus()) || "DISCREPANCY".equals(l.getLineStatus()));
        boolean anyDiscrepancy = asn.getLines().stream()
                .anyMatch(l -> "DISCREPANCY".equals(l.getLineStatus()));

        if (allDone) {
            asn.setStatus(anyDiscrepancy ? "CLOSED_WITH_VARIANCE" : "RECEIVED");
        } else {
            asn.setStatus("RECEIVING_IN_PROGRESS");
        }

        return asnRepository.save(asn);
    }

    public AdvanceShippingNotice getByAsnNumber(String asnNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(null);
        return asnRepository.findByTenantIdAndWarehouseIdAndAsnNumber(tenantId, warehouseId, asnNumber)
                .orElseThrow(() -> new IllegalArgumentException("ASN not found: " + asnNumber));
    }

    public List<AdvanceShippingNotice> listAsns(String status, String poNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(null);
        if (status != null && !status.isBlank()) {
            return asnRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        if (poNumber != null && !poNumber.isBlank()) {
            return asnRepository.findByTenantIdAndWarehouseIdAndPoNumber(tenantId, warehouseId, poNumber);
        }
        return asnRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    private void validateAgainstPurchaseOrder(String poNumber, AsnLine asnLine) {
        PurchaseOrder po = purchaseOrderService.getPurchaseOrder(poNumber);
        if (!"APPROVED".equals(po.getStatus()) && !"PARTIALLY_RECEIVED".equals(po.getStatus())) {
            throw new IllegalStateException(
                    "Cannot create ASN against PO " + poNumber + " in status: " + po.getStatus());
        }

        PurchaseOrderLine poLine = po.getLines().stream()
                .filter(l -> asnLine.getSkuCode().equalsIgnoreCase(l.getSkuCode()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "SKU " + asnLine.getSkuCode() + " does not exist on PO " + poNumber));

        double tolerancePct = poLine.getOverDeliveryTolerancePct() != null ? poLine.getOverDeliveryTolerancePct() : 0.0;
        double maxAllowedOpen = (poLine.getOrderedQty() * (1.0 + tolerancePct / 100.0))
                - (poLine.getReceivedQty() != null ? poLine.getReceivedQty() : 0.0);

        if (asnLine.getShippedQty() > maxAllowedOpen) {
            throw new IllegalStateException(String.format(
                    "ASN shippedQty %.2f for SKU %s exceeds open PO allowable qty %.2f on %s",
                    asnLine.getShippedQty(), asnLine.getSkuCode(), maxAllowedOpen, poNumber
            ));
        }
    }

    private String requireWarehouseId(String payloadWh) {
        String wh = (payloadWh != null && !payloadWh.isBlank()) ? payloadWh : TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header or warehouseId field is required");
        }
        return wh;
    }
}