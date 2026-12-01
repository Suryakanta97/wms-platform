package com.wms.inventory.transfer.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.inventory.stock.dto.StockMovementRequest;
import com.wms.inventory.stock.model.InventoryBalance;
import com.wms.inventory.stock.repository.InventoryBalanceRepository;
import com.wms.inventory.stock.service.InventoryManagementService;
import com.wms.inventory.transfer.dto.CreateStockTransferRequest;
import com.wms.inventory.transfer.dto.DispatchTransferRequest;
import com.wms.inventory.transfer.dto.ReceiveOrCompleteTransferRequest;
import com.wms.inventory.transfer.dto.ReceiveOrCompleteTransferRequest.LineConfirmationInput;
import com.wms.inventory.transfer.model.StockTransferLine;
import com.wms.inventory.transfer.model.StockTransferOrder;
import com.wms.inventory.transfer.repository.StockTransferOrderRepository;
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
public class StockTransferService {

    private static final String INVENTORY_MOVEMENTS_TOPIC = "wms.inventory.movements";

    private final StockTransferOrderRepository transferRepository;
    private final InventoryBalanceRepository balanceRepository;
    private final InventoryManagementService inventoryService;
    private final OutboxPublisher outboxPublisher;

    /**
     * Creates a Stock Transfer Order (BIN_TO_BIN, ZONE_TO_ZONE, LPN_SPLIT_MERGE, or INTER_WAREHOUSE).
     * Validates source availableQty upfront and optionally executes intra-warehouse moves immediately.
     */
    @Transactional
    public StockTransferOrder createTransfer(CreateStockTransferRequest req) {
        String tenantId = TenantContext.getTenantId();
        String sourceWarehouseId = requireWarehouseId();

        String transferType = (req.getTransferType() != null && !req.getTransferType().isBlank())
                ? req.getTransferType().trim().toUpperCase()
                : "BIN_TO_BIN";

        String destWarehouseId = (req.getDestinationWarehouseId() != null && !req.getDestinationWarehouseId().isBlank())
                ? req.getDestinationWarehouseId().trim()
                : sourceWarehouseId;

        if ("INTER_WAREHOUSE".equals(transferType) && sourceWarehouseId.equalsIgnoreCase(destWarehouseId)) {
            throw new IllegalArgumentException(
                    "destinationWarehouseId must differ from sourceWarehouseId (" + sourceWarehouseId + ") for INTER_WAREHOUSE transfers");
        }
        if (!"INTER_WAREHOUSE".equals(transferType) && !sourceWarehouseId.equalsIgnoreCase(destWarehouseId)) {
            transferType = "INTER_WAREHOUSE";
        }

        String transferNumber = (req.getTransferNumber() != null && !req.getTransferNumber().isBlank())
                ? req.getTransferNumber().trim()
                : "TRF-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        transferRepository.findByTenantIdAndTransferNumber(tenantId, transferNumber)
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Stock transfer already exists: " + transferNumber);
                });

        Set<Integer> seenLines = new HashSet<>();
        double totalRequested = 0.0;

        for (StockTransferLine line : req.getLines()) {
            if (!seenLines.add(line.getLineNumber())) {
                throw new IllegalArgumentException("Duplicate lineNumber " + line.getLineNumber() + " on transfer " + transferNumber);
            }
            String normLot = normalizeLot(line.getLotNumber());
            line.setLotNumber(normLot);

            // Validate source balance exists and has sufficient availableQty
            InventoryBalance sourceBal = balanceRepository
                    .findByTenantIdAndWarehouseIdAndLocationCodeAndLpnAndSkuCodeAndLotNumber(
                            tenantId, sourceWarehouseId, line.getSourceLocationCode().trim(),
                            line.getSourceLpn().trim(), line.getSkuCode().trim(), normLot)
                    .orElseThrow(() -> new IllegalArgumentException(String.format(
                            "Line %d: Source stock not found in %s at bin=%s lpn=%s sku=%s lot=%s",
                            line.getLineNumber(), sourceWarehouseId, line.getSourceLocationCode(),
                            line.getSourceLpn(), line.getSkuCode(), normLot
                    )));

            if (sourceBal.getAvailableQty() + 0.001 < line.getRequestedQty()) {
                throw new IllegalStateException(String.format(
                        "Line %d: Insufficient availableQty (%.2f) at %s for transfer of %.2f",
                        line.getLineNumber(), sourceBal.getAvailableQty(), line.getSourceLocationCode(), line.getRequestedQty()
                ));
            }
            if (line.getExpiryDate() == null && sourceBal.getExpiryDate() != null) {
                line.setExpiryDate(sourceBal.getExpiryDate());
            }

            line.setDispatchedQty(0.0);
            line.setReceivedGoodQty(0.0);
            line.setReceivedDamagedQty(0.0);
            line.setLineStatus("PENDING");
            totalRequested += line.getRequestedQty();
        }

        StockTransferOrder order = new StockTransferOrder();
        order.setTenantId(tenantId);
        order.setWarehouseId(sourceWarehouseId);
        order.setTransferNumber(transferNumber);
        order.setTransferType(transferType);
        order.setOwnerCustomerCode(req.getOwnerCustomerCode());
        order.setSourceWarehouseId(sourceWarehouseId);
        order.setDestinationWarehouseId(destWarehouseId);
        order.setPriority(req.getPriority() != null ? req.getPriority().trim().toUpperCase() : "NORMAL");
        order.setReasonCode(req.getReasonCode());
        order.setCarrierCode(req.getCarrierCode());
        order.setVehicleNumber(req.getVehicleNumber());
        order.setDriverName(req.getDriverName());
        order.setWaybillOrEwayBillNumber(req.getWaybillOrEwayBillNumber());
        order.setSealNumber(req.getSealNumber());
        order.setRequireDestinationQc(req.isRequireDestinationQc());
        order.setTotalLines(req.getLines().size());
        order.setTotalRequestedQty(Math.round(totalRequested * 1000.0) / 1000.0);
        order.setRequestedByOperatorId(req.getRequestedByOperatorId());
        order.setAssignedOperatorId(req.getAssignedOperatorId());
        order.setStatus("CREATED");
        order.setLines(req.getLines());
        order.setCustomAttributes(req.getCustomAttributes());

        StockTransferOrder saved = transferRepository.save(order);

        outboxPublisher.recordEvent(
                tenantId,
                "StockTransferOrder",
                saved.getId(),
                "STOCK_TRANSFER_CREATED",
                INVENTORY_MOVEMENTS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", sourceWarehouseId),
                        Map.entry("transferNumber", saved.getTransferNumber()),
                        Map.entry("transferType", saved.getTransferType()),
                        Map.entry("sourceWarehouseId", saved.getSourceWarehouseId()),
                        Map.entry("destinationWarehouseId", saved.getDestinationWarehouseId()),
                        Map.entry("totalLines", saved.getTotalLines()),
                        Map.entry("totalRequestedQty", saved.getTotalRequestedQty())
                )
        );

        // If executeImmediately == true on an intra-warehouse transfer, execute the move right away
        if (req.isExecuteImmediately() && !"INTER_WAREHOUSE".equals(transferType)) {
            ReceiveOrCompleteTransferRequest autoConfirm = new ReceiveOrCompleteTransferRequest();
            autoConfirm.setOperatorId(req.getRequestedByOperatorId() != null ? req.getRequestedByOperatorId() : "SYSTEM");
            return completeOrReceiveTransfer(saved.getTransferNumber(), autoConfirm);
        }

        return saved;
    }

    /**
     * Dispatches an Inter-Warehouse (or two-step cross-zone) Stock Transfer from the origin warehouse,
     * shifting stock from availableQty into inTransitQty.
     */
    @Transactional
    public StockTransferOrder dispatchTransfer(String transferNumber, DispatchTransferRequest req) {
        String tenantId = TenantContext.getTenantId();
        String currentWarehouseId = requireWarehouseId();

        StockTransferOrder order = getByTransferNumber(transferNumber);
        if (!order.getSourceWarehouseId().equalsIgnoreCase(currentWarehouseId)) {
            throw new IllegalArgumentException(String.format(
                    "Transfer %s must be dispatched from origin warehouse %s (current header: %s)",
                    transferNumber, order.getSourceWarehouseId(), currentWarehouseId
            ));
        }
        if (!"CREATED".equals(order.getStatus())) {
            throw new IllegalStateException("Only CREATED transfers can be dispatched. Current status: " + order.getStatus());
        }

        if (req.getCarrierCode() != null && !req.getCarrierCode().isBlank()) {
            order.setCarrierCode(req.getCarrierCode().trim());
        }
        if (req.getVehicleNumber() != null && !req.getVehicleNumber().isBlank()) {
            order.setVehicleNumber(req.getVehicleNumber().trim().toUpperCase());
        }
        if (req.getDriverName() != null && !req.getDriverName().isBlank()) {
            order.setDriverName(req.getDriverName().trim());
        }
        if (req.getWaybillOrEwayBillNumber() != null && !req.getWaybillOrEwayBillNumber().isBlank()) {
            order.setWaybillOrEwayBillNumber(req.getWaybillOrEwayBillNumber().trim());
        }
        if (req.getSealNumber() != null && !req.getSealNumber().isBlank()) {
            order.setSealNumber(req.getSealNumber().trim());
        }

        double totalDispatched = 0.0;
        for (StockTransferLine line : order.getLines()) {
            inventoryService.dispatchInterWarehouseStock(
                    order.getTransferNumber(),
                    line.getSourceLocationCode(),
                    line.getSourceLpn(),
                    line.getSkuCode(),
                    line.getLotNumber(),
                    line.getRequestedQty(),
                    order.getDestinationWarehouseId(),
                    req.getOperatorId()
            );
            line.setDispatchedQty(line.getRequestedQty());
            line.setLineStatus("IN_TRANSIT");
            totalDispatched += line.getRequestedQty();
        }

        order.setTotalDispatchedQty(Math.round(totalDispatched * 1000.0) / 1000.0);
        order.setDispatchedByOperatorId(req.getOperatorId());
        order.setDispatchedAt(Instant.now());
        order.setStatus("IN_TRANSIT");

        StockTransferOrder saved = transferRepository.save(order);

        outboxPublisher.recordEvent(
                tenantId,
                "StockTransferOrder",
                saved.getId(),
                "STOCK_TRANSFER_DISPATCHED",
                INVENTORY_MOVEMENTS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", currentWarehouseId),
                        Map.entry("transferNumber", saved.getTransferNumber()),
                        Map.entry("transferType", saved.getTransferType()),
                        Map.entry("sourceWarehouseId", saved.getSourceWarehouseId()),
                        Map.entry("destinationWarehouseId", saved.getDestinationWarehouseId()),
                        Map.entry("vehicleNumber", safeStr(saved.getVehicleNumber(), "")),
                        Map.entry("sealNumber", safeStr(saved.getSealNumber(), "")),
                        Map.entry("totalDispatchedQty", saved.getTotalDispatchedQty()),
                        Map.entry("dispatchedBy", req.getOperatorId())
                )
        );
        return saved;
    }

    /**
     * Completes an intra-warehouse transfer (BIN_TO_BIN / ZONE_TO_ZONE / LPN_SPLIT_MERGE)
     * OR receives an IN_TRANSIT Inter-Warehouse transfer at the destination warehouse.
     */
    @Transactional
    public StockTransferOrder completeOrReceiveTransfer(String transferNumber, ReceiveOrCompleteTransferRequest req) {
        String tenantId = TenantContext.getTenantId();
        String currentWarehouseId = requireWarehouseId();

        StockTransferOrder order = getByTransferNumber(transferNumber);
        if ("COMPLETED".equals(order.getStatus()) || "COMPLETED_WITH_DISCREPANCY".equals(order.getStatus())
                || "CANCELLED".equals(order.getStatus())) {
            throw new IllegalStateException("Stock transfer is already closed with status: " + order.getStatus());
        }

        boolean isInterWarehouse = "INTER_WAREHOUSE".equalsIgnoreCase(order.getTransferType());

        if (isInterWarehouse) {
            if (!"IN_TRANSIT".equals(order.getStatus())) {
                throw new IllegalStateException(
                        "Inter-warehouse transfer must be IN_TRANSIT before destination receipt. Current: " + order.getStatus());
            }
            if (!order.getDestinationWarehouseId().equalsIgnoreCase(currentWarehouseId)) {
                throw new IllegalArgumentException(String.format(
                        "Inter-warehouse transfer %s must be received at destination warehouse %s (current header: %s)",
                        transferNumber, order.getDestinationWarehouseId(), currentWarehouseId
                ));
            }
        } else if (!order.getSourceWarehouseId().equalsIgnoreCase(currentWarehouseId)) {
            throw new IllegalArgumentException(String.format(
                    "Intra-warehouse transfer %s belongs to warehouse %s (current header: %s)",
                    transferNumber, order.getSourceWarehouseId(), currentWarehouseId
            ));
        }

        Map<Integer, LineConfirmationInput> confirmMap = (req.getLineConfirmations() != null)
                ? req.getLineConfirmations().stream()
                .collect(java.util.stream.Collectors.toMap(LineConfirmationInput::getLineNumber, c -> c))
                : Map.of();

        Instant now = Instant.now();
        boolean anyDiscrepancy = false;

        for (StockTransferLine line : order.getLines()) {
            LineConfirmationInput conf = confirmMap.get(line.getLineNumber());

            String effectiveDestLoc = (conf != null && conf.getScannedDestinationLocationCode() != null
                    && !conf.getScannedDestinationLocationCode().isBlank())
                    ? conf.getScannedDestinationLocationCode().trim()
                    : line.getDestinationLocationCode();

            String effectiveTargetLpn = (conf != null && conf.getTargetLpn() != null && !conf.getTargetLpn().isBlank())
                    ? conf.getTargetLpn().trim()
                    : line.getTargetLpn();

            double expectedQty = isInterWarehouse ? line.getDispatchedQty() : line.getRequestedQty();
            double goodQty = (conf != null && conf.getReceivedGoodQty() != null)
                    ? conf.getReceivedGoodQty()
                    : expectedQty;
            double damagedQty = (conf != null && conf.getReceivedDamagedQty() != null)
                    ? conf.getReceivedDamagedQty()
                    : 0.0;

            if (goodQty + damagedQty > expectedQty + 0.001) {
                throw new IllegalArgumentException(String.format(
                        "Line %d: Received total (%.2f) exceeds expected transfer quantity (%.2f)",
                        line.getLineNumber(), goodQty + damagedQty, expectedQty
                ));
            }

            if (isInterWarehouse) {
                inventoryService.receiveInterWarehouseStock(
                        order.getTransferNumber(),
                        order.getSourceWarehouseId(),
                        line.getSourceLocationCode(),
                        line.getSourceLpn(),
                        order.getDestinationWarehouseId(),
                        effectiveDestLoc,
                        effectiveTargetLpn,
                        line.getSkuCode(),
                        line.getUom(),
                        line.getLotNumber(),
                        line.getExpiryDate(),
                        expectedQty,
                        goodQty,
                        damagedQty,
                        order.isRequireDestinationQc(),
                        req.getOperatorId()
                );
            } else {
                // Intra-warehouse transfer (BIN_TO_BIN / ZONE_TO_ZONE / LPN_SPLIT_MERGE)
                if (goodQty > 0.0) {
                    StockMovementRequest moveReq = StockMovementRequest.builder()
                            .movementType("TRANSFER")
                            .referenceDocumentType("STOCK_TRANSFER_ORDER")
                            .referenceDocumentNumber(order.getTransferNumber())
                            .skuCode(line.getSkuCode())
                            .uom(line.getUom())
                            .lpn(line.getSourceLpn())
                            .targetLpn(effectiveTargetLpn)
                            .lotNumber(line.getLotNumber())
                            .expiryDate(line.getExpiryDate())
                            .fromLocationCode(line.getSourceLocationCode())
                            .toLocationCode(effectiveDestLoc)
                            .quantity(goodQty)
                            .operatorId(req.getOperatorId())
                            .build();
                    inventoryService.moveStock(moveReq);
                }
                line.setDispatchedQty(expectedQty);
            }

            boolean lineHasDiscrepancy = damagedQty > 0.001 || Math.abs((goodQty + damagedQty) - expectedQty) > 0.001;
            if (lineHasDiscrepancy) {
                anyDiscrepancy = true;
            }

            line.setDestinationLocationCode(effectiveDestLoc);
            line.setTargetLpn(effectiveTargetLpn);
            line.setReceivedGoodQty(Math.round(goodQty * 1000.0) / 1000.0);
            line.setReceivedDamagedQty(Math.round(damagedQty * 1000.0) / 1000.0);
            line.setDiscrepancyReason(conf != null ? conf.getDiscrepancyReason() : null);
            line.setLineStatus(lineHasDiscrepancy ? "DISCREPANCY" : "COMPLETED");
            line.setCompletedAt(now);
        }

        double totalDispatched = order.getLines().stream().mapToDouble(StockTransferLine::getDispatchedQty).sum();
        double totalGood = order.getLines().stream().mapToDouble(StockTransferLine::getReceivedGoodQty).sum();
        double totalDamaged = order.getLines().stream().mapToDouble(StockTransferLine::getReceivedDamagedQty).sum();

        order.setTotalDispatchedQty(Math.round(totalDispatched * 1000.0) / 1000.0);
        order.setTotalReceivedGoodQty(Math.round(totalGood * 1000.0) / 1000.0);
        order.setTotalReceivedDamagedQty(Math.round(totalDamaged * 1000.0) / 1000.0);
        order.setReceivedByOperatorId(req.getOperatorId());
        order.setCompletedAt(now);
        order.setStatus(anyDiscrepancy ? "COMPLETED_WITH_DISCREPANCY" : "COMPLETED");

        StockTransferOrder saved = transferRepository.save(order);

        outboxPublisher.recordEvent(
                tenantId,
                "StockTransferOrder",
                saved.getId(),
                "STOCK_TRANSFER_COMPLETED",
                INVENTORY_MOVEMENTS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", currentWarehouseId),
                        Map.entry("transferNumber", saved.getTransferNumber()),
                        Map.entry("transferType", saved.getTransferType()),
                        Map.entry("sourceWarehouseId", saved.getSourceWarehouseId()),
                        Map.entry("destinationWarehouseId", saved.getDestinationWarehouseId()),
                        Map.entry("totalReceivedGoodQty", saved.getTotalReceivedGoodQty()),
                        Map.entry("totalReceivedDamagedQty", saved.getTotalReceivedDamagedQty()),
                        Map.entry("status", saved.getStatus()),
                        Map.entry("completedBy", req.getOperatorId())
                )
        );
        return saved;
    }

    @Transactional
    public StockTransferOrder cancelTransfer(String transferNumber, String reason) {
        StockTransferOrder order = getByTransferNumber(transferNumber);
        if (!"CREATED".equals(order.getStatus())) {
            throw new IllegalStateException(
                    "Only CREATED transfers can be cancelled (current status: " + order.getStatus() + ")");
        }
        order.setStatus("CANCELLED");
        order.setCancelReason(reason != null && !reason.isBlank() ? reason : "Cancelled by supervisor");
        return transferRepository.save(order);
    }

    public StockTransferOrder getByTransferNumber(String transferNumber) {
        String tenantId = TenantContext.getTenantId();
        return transferRepository.findByTenantIdAndTransferNumber(tenantId, transferNumber)
                .orElseThrow(() -> new IllegalArgumentException("Stock transfer not found: " + transferNumber));
    }

    public List<StockTransferOrder> listTransfers(String direction, String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        if ("INCOMING".equalsIgnoreCase(direction)) {
            return (status != null && !status.isBlank())
                    ? transferRepository.findByTenantIdAndDestinationWarehouseIdAndStatus(
                    tenantId, warehouseId, status.toUpperCase())
                    : transferRepository.findByTenantIdAndDestinationWarehouseId(tenantId, warehouseId);
        }
        return (status != null && !status.isBlank())
                ? transferRepository.findByTenantIdAndSourceWarehouseIdAndStatus(
                tenantId, warehouseId, status.toUpperCase())
                : transferRepository.findByTenantIdAndSourceWarehouseId(tenantId, warehouseId);
    }

    private String normalizeLot(String lot) {
        return (lot == null || lot.isBlank() || "null".equalsIgnoreCase(lot)) ? "NONE" : lot.trim();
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