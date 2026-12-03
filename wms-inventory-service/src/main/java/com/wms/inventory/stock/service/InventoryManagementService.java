package com.wms.inventory.stock.service;

import com.wms.common.idempotency.IdempotencyService;
import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.inventory.stock.dto.SkuAvailabilitySummary;
import com.wms.inventory.stock.dto.StockBlockRequest;
import com.wms.inventory.stock.dto.StockMovementRequest;
import com.wms.inventory.stock.dto.StockReservationRequest;
import com.wms.inventory.stock.model.InventoryBalance;
import com.wms.inventory.stock.model.InventoryTransaction;
import com.wms.inventory.stock.repository.InventoryBalanceRepository;
import com.wms.inventory.stock.repository.InventoryTransactionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class InventoryManagementService {

    private static final String INVENTORY_MOVEMENTS_TOPIC = "wms.inventory.movements";
    private static final Duration LOCK_TTL = Duration.ofSeconds(10);

    private final InventoryBalanceRepository balanceRepository;
    private final InventoryTransactionRepository transactionRepository;
    private final IdempotencyService idempotencyService;
    private final OutboxPublisher outboxPublisher;

    /**
     * Backward-compatible overload for callers without explicit owner or 15-lottable attributes.
     */
    @Transactional
    public InventoryBalance bookInboundReceipt(
            String sourceDocType,
            String sourceDocNumber,
            String locationCode,
            String lpn,
            String skuCode,
            String uom,
            String lotNumber,
            LocalDate expiryDate,
            double goodQty,
            double damagedQty,
            String dispositionStatus,
            String performedBy) {
        return bookInboundReceipt(
                sourceDocType, sourceDocNumber, null, locationCode, lpn, skuCode, uom,
                lotNumber, expiryDate, goodQty, damagedQty, dispositionStatus, performedBy, Map.of()
        );
    }

    /**
     * Backward-compatible overload for callers with lottables but no explicit owner.
     */
    @Transactional
    public InventoryBalance bookInboundReceipt(
            String sourceDocType,
            String sourceDocNumber,
            String locationCode,
            String lpn,
            String skuCode,
            String uom,
            String lotNumber,
            LocalDate expiryDate,
            double goodQty,
            double damagedQty,
            String dispositionStatus,
            String performedBy,
            Map<String, Object> incomingLottables) {
        return bookInboundReceipt(
                sourceDocType, sourceDocNumber, null, locationCode, lpn, skuCode, uom,
                lotNumber, expiryDate, goodQty, damagedQty, dispositionStatus, performedBy, incomingLottables
        );
    }

    /**
     * Books newly received goods and persists owner and lottable metadata atomically.
     */
    @Transactional
    public InventoryBalance bookInboundReceipt(
            String sourceDocType,
            String sourceDocNumber,
            String ownerCustomerCode,
            String locationCode,
            String lpn,
            String skuCode,
            String uom,
            String lotNumber,
            LocalDate expiryDate,
            double goodQty,
            double damagedQty,
            String dispositionStatus,
            String performedBy,
            Map<String, Object> incomingLottables) {

        // Delegate to main implementation with ownerCustomerCode
        return doBookInboundReceipt(sourceDocType, sourceDocNumber, ownerCustomerCode,
                locationCode, lpn, skuCode, uom, lotNumber, expiryDate,
                goodQty, damagedQty, dispositionStatus, performedBy, incomingLottables);
    }

    /**
     * Main implementation that persists ownerCustomerCode and lottables atomically.
     */
    private InventoryBalance doBookInboundReceipt(
            String sourceDocType,
            String sourceDocNumber,
            String ownerCustomerCode,
            String locationCode,
            String lpn,
            String skuCode,
            String uom,
            String lotNumber,
            LocalDate expiryDate,
            double goodQty,
            double damagedQty,
            String dispositionStatus,
            String performedBy,
            Map<String, Object> incomingLottables) {

        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        String normalizedLot = normalizeLot(lotNumber);
        String lockKey = "sku:" + skuCode;

        acquireSkuLock(tenantId, lockKey);
        try {
            InventoryBalance balance = getOrCreateBalance(
                    tenantId, warehouseId, locationCode, lpn, skuCode, uom, normalizedLot, expiryDate);

            // Persist owner customer code atomically with stock quantities
            if (ownerCustomerCode != null && !ownerCustomerCode.isBlank()) {
                balance.setOwnerCustomerCode(ownerCustomerCode.trim().toUpperCase());
            }

            if (goodQty > 0.0) {
                if ("QC_HOLD".equalsIgnoreCase(dispositionStatus)) {
                    balance.setBlockedQty(balance.getBlockedQty() + goodQty);
                    balance.setStockStatus("QC_HOLD");
                    balance.setHoldReason("Pending inbound quality inspection");
                } else {
                    balance.setAvailableQty(balance.getAvailableQty() + goodQty);
                    balance.setStockStatus("AVAILABLE");
                }

                recordLedger(
                        tenantId, warehouseId, "RECEIPT", sourceDocType, sourceDocNumber,
                        skuCode, uom, lpn, normalizedLot, null, locationCode, goodQty,
                        "QC_HOLD".equalsIgnoreCase(dispositionStatus) ? "BLOCKED" : "AVAILABLE",
                        dispositionStatus, performedBy
                );
            }

            if (damagedQty > 0.0) {
                balance.setBlockedQty(balance.getBlockedQty() + damagedQty);
                if (goodQty <= 0.0) {
                    balance.setStockStatus("DAMAGED_HOLD");
                    balance.setHoldReason("Damaged on receipt");
                }

                recordLedger(
                        tenantId, warehouseId, "RECEIPT_DAMAGED", sourceDocType, sourceDocNumber,
                        skuCode, uom, lpn, normalizedLot, null, locationCode, damagedQty,
                        "BLOCKED", "DAMAGED_ON_RECEIPT", performedBy
                );
            }

            if (incomingLottables != null && !incomingLottables.isEmpty()) {
                if (balance.getLottables() == null) {
                    balance.setLottables(new LinkedHashMap<>());
                }
                balance.getLottables().putAll(incomingLottables);
            }

            balance.setLastMovementAt(Instant.now());
            balance.recalculateOnHand();
            balance.computeLotxLocxId();
            InventoryBalance saved = balanceRepository.save(balance);

            emitInventoryEvent(tenantId, warehouseId, "INVENTORY_RECEIVED", saved, null, locationCode, goodQty + damagedQty);
            return saved;
        } finally {
            idempotencyService.releaseLock(tenantId, lockKey);
        }
    }

    /**
     * Applies Module 07 Quality Control decision:
     * Moves acceptedQty from blockedQty -> availableQty, and shifts rejectedQty to quarantineLocationCode.
     */
    @Transactional
    public InventoryBalance applyQcOutcome(
            String inspectionNumber,
            String lpn,
            String skuCode,
            String lotNumber,
            double acceptedQty,
            double rejectedQty,
            String quarantineLocationCode,
            String performedBy) {

        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        String normalizedLot = normalizeLot(lotNumber);
        String lockKey = "sku:" + skuCode;

        acquireSkuLock(tenantId, lockKey);
        try {
            InventoryBalance source = balanceRepository.findByTenantIdAndWarehouseIdAndLpn(tenantId, warehouseId, lpn)
                    .stream()
                    .filter(b -> skuCode.equalsIgnoreCase(b.getSkuCode()) && b.getBlockedQty() > 0.0)
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException(
                            "No QC-blocked inventory found for LPN " + lpn + " and SKU " + skuCode));

            double totalInspected = acceptedQty + rejectedQty;
            if (source.getBlockedQty() + 0.001 < totalInspected) {
                throw new IllegalStateException(String.format(
                        "Insufficient blockedQty (%.2f) on LPN %s to apply QC outcome (%.2f)",
                        source.getBlockedQty(), lpn, totalInspected
                ));
            }

            // Deduct inspected total from blockedQty
            source.setBlockedQty(Math.max(0.0, source.getBlockedQty() - totalInspected));

            if (acceptedQty > 0.0) {
                source.setAvailableQty(source.getAvailableQty() + acceptedQty);
                recordLedger(
                        tenantId, warehouseId, "QC_RELEASE", "QC_INSPECTION", inspectionNumber,
                        skuCode, source.getUom(), lpn, normalizedLot,
                        source.getLocationCode(), source.getLocationCode(), acceptedQty,
                        "AVAILABLE", "QC_PASSED", performedBy
                );
            }

            source.setLastMovementAt(Instant.now());
            source.recalculateOnHand();
            source.computeLotxLocxId();
            InventoryBalance savedSource = balanceRepository.save(source);

            if (rejectedQty > 0.0) {
                String quarantineLoc = (quarantineLocationCode != null && !quarantineLocationCode.isBlank())
                        ? quarantineLocationCode
                        : "ZONE-QUARANTINE-01";
                InventoryBalance quarantineBal = getOrCreateBalance(
                        tenantId, warehouseId, quarantineLoc, lpn, skuCode,
                        source.getUom(), normalizedLot, source.getExpiryDate());
                quarantineBal.setBlockedQty(quarantineBal.getBlockedQty() + rejectedQty);
                quarantineBal.setStockStatus("BLOCKED");
                quarantineBal.setHoldReason("Rejected by QC Inspection " + inspectionNumber);
                if (source.getLottables() != null && !source.getLottables().isEmpty()) {
                    if (quarantineBal.getLottables() == null) {
                        quarantineBal.setLottables(new LinkedHashMap<>());
                    }
                    quarantineBal.getLottables().putAll(source.getLottables());
                }
                quarantineBal.setOwnerCustomerCode(source.getOwnerCustomerCode());
                quarantineBal.setLastMovementAt(Instant.now());
                quarantineBal.recalculateOnHand();
                quarantineBal.computeLotxLocxId();
                balanceRepository.save(quarantineBal);

                recordLedger(
                        tenantId, warehouseId, "QC_REJECT", "QC_INSPECTION", inspectionNumber,
                        skuCode, source.getUom(), lpn, normalizedLot,
                        source.getLocationCode(), quarantineLoc, rejectedQty,
                        "BLOCKED", "QC_REJECTED", performedBy
                );
            }

            emitInventoryEvent(tenantId, warehouseId, "INVENTORY_QC_UPDATED", savedSource,
                    source.getLocationCode(), savedSource.getLocationCode(), totalInspected);
            return savedSource;
        } finally {
            idempotencyService.releaseLock(tenantId, lockKey);
        }
    }

    /**
     * Moves stock between bins/LPNs (used by Module 09 Putaway, Module 11 Replenishment, and Module 27 Transfers).
     */
    @Transactional
    public InventoryBalance moveStock(StockMovementRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        String normalizedLot = normalizeLot(req.getLotNumber());
        String lockKey = "sku:" + req.getSkuCode();

        acquireSkuLock(tenantId, lockKey);
        try {
            InventoryBalance source = balanceRepository
                    .findByTenantIdAndWarehouseIdAndLocationCodeAndLpnAndSkuCodeAndLotNumber(
                            tenantId, warehouseId, req.getFromLocationCode(), req.getLpn(), req.getSkuCode(), normalizedLot)
                    .orElseThrow(() -> new IllegalArgumentException(String.format(
                            "Source inventory not found at bin=%s lpn=%s sku=%s lot=%s",
                            req.getFromLocationCode(), req.getLpn(), req.getSkuCode(), normalizedLot
                    )));

            if (source.getAvailableQty() + 0.001 < req.getQuantity()) {
                throw new IllegalStateException(String.format(
                        "Insufficient availableQty (%.2f) at %s for move of %.2f",
                        source.getAvailableQty(), req.getFromLocationCode(), req.getQuantity()
                ));
            }

            source.setAvailableQty(Math.max(0.0, source.getAvailableQty() - req.getQuantity()));
            source.setLastMovementAt(Instant.now());
            source.recalculateOnHand();
            source.computeLotxLocxId();
            balanceRepository.save(source);

            String destLpn = (req.getTargetLpn() != null && !req.getTargetLpn().isBlank())
                    ? req.getTargetLpn()
                    : req.getLpn();

            InventoryBalance dest = getOrCreateBalance(
                    tenantId, warehouseId, req.getToLocationCode(), destLpn,
                    req.getSkuCode(), req.getUom(), normalizedLot,
                    req.getExpiryDate() != null ? req.getExpiryDate() : source.getExpiryDate());

            dest.setAvailableQty(dest.getAvailableQty() + req.getQuantity());
            dest.setStockStatus("AVAILABLE");
            if (source.getLottables() != null && !source.getLottables().isEmpty()) {
                if (dest.getLottables() == null) {
                    dest.setLottables(new LinkedHashMap<>());
                }
                dest.getLottables().putAll(source.getLottables());
            }
            dest.setOwnerCustomerCode(source.getOwnerCustomerCode());
            dest.setLastMovementAt(Instant.now());
            dest.recalculateOnHand();
            dest.computeLotxLocxId();
            InventoryBalance savedDest = balanceRepository.save(dest);

            String txnType = req.getMovementType() != null ? req.getMovementType().toUpperCase() : "TRANSFER";
            recordLedger(
                    tenantId, warehouseId, txnType,
                    req.getReferenceDocumentType(), req.getReferenceDocumentNumber(),
                    req.getSkuCode(), req.getUom(), destLpn, normalizedLot,
                    req.getFromLocationCode(), req.getToLocationCode(), req.getQuantity(),
                    "AVAILABLE", txnType, req.getOperatorId()
            );

            emitInventoryEvent(tenantId, warehouseId, "INVENTORY_MOVED", savedDest,
                    req.getFromLocationCode(), req.getToLocationCode(), req.getQuantity());
            return savedDest;
        } finally {
            idempotencyService.releaseLock(tenantId, lockKey);
        }
    }

    /**
     * Reserves available stock against a Sales Order, Wave, or Knitting Order (Module 13 Allocation).
     * Shifts quantity from availableQty -> reservedQty.
     */
    @Transactional
    public InventoryBalance reserveStock(StockReservationRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        String normalizedLot = normalizeLot(req.getLotNumber());
        String lockKey = "sku:" + req.getSkuCode();

        acquireSkuLock(tenantId, lockKey);
        try {
            InventoryBalance balance = balanceRepository
                    .findByTenantIdAndWarehouseIdAndLocationCodeAndLpnAndSkuCodeAndLotNumber(
                            tenantId, warehouseId, req.getLocationCode(), req.getLpn(), req.getSkuCode(), normalizedLot)
                    .orElseThrow(() -> new IllegalArgumentException("Inventory record not found for reservation"));

            if (balance.getAvailableQty() + 0.001 < req.getQuantity()) {
                throw new IllegalStateException(String.format(
                        "Cannot reserve %.2f of SKU %s at %s; only %.2f available",
                        req.getQuantity(), req.getSkuCode(), req.getLocationCode(), balance.getAvailableQty()
                ));
            }

            balance.setAvailableQty(Math.max(0.0, balance.getAvailableQty() - req.getQuantity()));
            balance.setReservedQty(balance.getReservedQty() + req.getQuantity());
            balance.setLastMovementAt(Instant.now());
            balance.recalculateOnHand();
            balance.computeLotxLocxId();
            InventoryBalance saved = balanceRepository.save(balance);

            recordLedger(
                    tenantId, warehouseId, "RESERVE",
                    req.getReferenceDocumentType(), req.getReferenceDocumentNumber(),
                    req.getSkuCode(), saved.getUom(), req.getLpn(), normalizedLot,
                    req.getLocationCode(), req.getLocationCode(), req.getQuantity(),
                    "RESERVED", "ALLOCATED", req.getOperatorId()
            );

            emitInventoryEvent(tenantId, warehouseId, "INVENTORY_RESERVED", saved,
                    req.getLocationCode(), req.getLocationCode(), req.getQuantity());
            return saved;
        } finally {
            idempotencyService.releaseLock(tenantId, lockKey);
        }
    }

    /**
     * Releases previously reserved stock back to availableQty (e.g., on order cancellation or short-pick).
     */
    @Transactional
    public InventoryBalance releaseReservation(StockReservationRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        String normalizedLot = normalizeLot(req.getLotNumber());
        String lockKey = "sku:" + req.getSkuCode();

        acquireSkuLock(tenantId, lockKey);
        try {
            InventoryBalance balance = balanceRepository
                    .findByTenantIdAndWarehouseIdAndLocationCodeAndLpnAndSkuCodeAndLotNumber(
                            tenantId, warehouseId, req.getLocationCode(), req.getLpn(), req.getSkuCode(), normalizedLot)
                    .orElseThrow(() -> new IllegalArgumentException("Inventory record not found for reservation release"));

            if (balance.getReservedQty() + 0.001 < req.getQuantity()) {
                throw new IllegalStateException(String.format(
                        "Cannot release %.2f reserved of SKU %s; only %.2f reserved",
                        req.getQuantity(), req.getSkuCode(), balance.getReservedQty()
                ));
            }

            balance.setReservedQty(Math.max(0.0, balance.getReservedQty() - req.getQuantity()));
            balance.setAvailableQty(balance.getAvailableQty() + req.getQuantity());
            balance.setLastMovementAt(Instant.now());
            balance.recalculateOnHand();
            InventoryBalance saved = balanceRepository.save(balance);

            recordLedger(
                    tenantId, warehouseId, "RELEASE_RESERVATION",
                    req.getReferenceDocumentType(), req.getReferenceDocumentNumber(),
                    req.getSkuCode(), saved.getUom(), req.getLpn(), normalizedLot,
                    req.getLocationCode(), req.getLocationCode(), req.getQuantity(),
                    "AVAILABLE", "RESERVATION_RELEASED", req.getOperatorId()
            );

            emitInventoryEvent(tenantId, warehouseId, "INVENTORY_UNRESERVED", saved,
                    req.getLocationCode(), req.getLocationCode(), req.getQuantity());
            return saved;
        } finally {
            idempotencyService.releaseLock(tenantId, lockKey);
        }
    }

    /**
     * Places available stock on administrative, quality, or cycle-count hold (availableQty -> blockedQty).
     */
    @Transactional
    public InventoryBalance blockStock(StockBlockRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        String normalizedLot = normalizeLot(req.getLotNumber());
        String lockKey = "sku:" + req.getSkuCode();

        acquireSkuLock(tenantId, lockKey);
        try {
            InventoryBalance balance = balanceRepository
                    .findByTenantIdAndWarehouseIdAndLocationCodeAndLpnAndSkuCodeAndLotNumber(
                            tenantId, warehouseId, req.getLocationCode(), req.getLpn(), req.getSkuCode(), normalizedLot)
                    .orElseThrow(() -> new IllegalArgumentException("Inventory record not found to block"));

            if (balance.getAvailableQty() + 0.001 < req.getQuantity()) {
                throw new IllegalStateException("Insufficient availableQty to block");
            }

            balance.setAvailableQty(Math.max(0.0, balance.getAvailableQty() - req.getQuantity()));
            balance.setBlockedQty(balance.getBlockedQty() + req.getQuantity());
            balance.setStockStatus(req.getHoldStatus() != null ? req.getHoldStatus().toUpperCase() : "BLOCKED");
            balance.setHoldReason(req.getReasonCode());
            balance.setLastMovementAt(Instant.now());
            balance.recalculateOnHand();
            InventoryBalance saved = balanceRepository.save(balance);

            recordLedger(
                    tenantId, warehouseId, "BLOCK", "HOLD_ACTION", req.getReasonCode(),
                    req.getSkuCode(), saved.getUom(), req.getLpn(), normalizedLot,
                    req.getLocationCode(), req.getLocationCode(), req.getQuantity(),
                    "BLOCKED", req.getReasonCode(), req.getOperatorId()
            );

            emitInventoryEvent(tenantId, warehouseId, "INVENTORY_BLOCKED", saved,
                    req.getLocationCode(), req.getLocationCode(), req.getQuantity());
            return saved;
        } finally {
            idempotencyService.releaseLock(tenantId, lockKey);
        }
    }

    /**
     * Releases blocked stock back to availableQty (blockedQty -> availableQty).
     */
    @Transactional
    public InventoryBalance unblockStock(StockBlockRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        String normalizedLot = normalizeLot(req.getLotNumber());
        String lockKey = "sku:" + req.getSkuCode();

        acquireSkuLock(tenantId, lockKey);
        try {
            InventoryBalance balance = balanceRepository
                    .findByTenantIdAndWarehouseIdAndLocationCodeAndLpnAndSkuCodeAndLotNumber(
                            tenantId, warehouseId, req.getLocationCode(), req.getLpn(), req.getSkuCode(), normalizedLot)
                    .orElseThrow(() -> new IllegalArgumentException("Inventory record not found to unblock"));

            if (balance.getBlockedQty() + 0.001 < req.getQuantity()) {
                throw new IllegalStateException("Insufficient blockedQty to unblock");
            }

            balance.setBlockedQty(Math.max(0.0, balance.getBlockedQty() - req.getQuantity()));
            balance.setAvailableQty(balance.getAvailableQty() + req.getQuantity());
            balance.setLastMovementAt(Instant.now());
            balance.recalculateOnHand();
            InventoryBalance saved = balanceRepository.save(balance);

            recordLedger(
                    tenantId, warehouseId, "UNBLOCK", "HOLD_RELEASE", req.getReasonCode(),
                    req.getSkuCode(), saved.getUom(), req.getLpn(), normalizedLot,
                    req.getLocationCode(), req.getLocationCode(), req.getQuantity(),
                    "AVAILABLE", req.getReasonCode(), req.getOperatorId()
            );

            emitInventoryEvent(tenantId, warehouseId, "INVENTORY_UNBLOCKED", saved,
                    req.getLocationCode(), req.getLocationCode(), req.getQuantity());
            return saved;
        } finally {
            idempotencyService.releaseLock(tenantId, lockKey);
        }
    }

    /**
     * Consumes stock from a bin/LPN (used by Module 08 Yarn Issue to Knitting Floor or Module 23 Shipment Dispatch).
     */
    @Transactional
    public InventoryBalance consumeStock(
            String refDocType,
            String refDocNumber,
            String locationCode,
            String lpn,
            String skuCode,
            String lotNumber,
            double quantity,
            boolean fromReservedBucket,
            String performedBy) {

        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        String normalizedLot = normalizeLot(lotNumber);
        String lockKey = "sku:" + skuCode;

        acquireSkuLock(tenantId, lockKey);
        try {
            InventoryBalance balance = balanceRepository
                    .findByTenantIdAndWarehouseIdAndLocationCodeAndLpnAndSkuCodeAndLotNumber(
                            tenantId, warehouseId, locationCode, lpn, skuCode, normalizedLot)
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Inventory not found at " + locationCode + " for LPN " + lpn));

            if (fromReservedBucket) {
                if (balance.getReservedQty() + 0.001 < quantity) {
                    throw new IllegalStateException("Insufficient reservedQty to ship/consume");
                }
                balance.setReservedQty(Math.max(0.0, balance.getReservedQty() - quantity));
            } else {
                if (balance.getAvailableQty() + 0.001 < quantity) {
                    throw new IllegalStateException("Insufficient availableQty to issue/consume");
                }
                balance.setAvailableQty(Math.max(0.0, balance.getAvailableQty() - quantity));
            }

            balance.setLastMovementAt(Instant.now());
            balance.recalculateOnHand();
            balance.computeLotxLocxId();
            InventoryBalance saved = balanceRepository.save(balance);

            recordLedger(
                    tenantId, warehouseId, refDocType, refDocType, refDocNumber,
                    skuCode, saved.getUom(), lpn, normalizedLot,
                    locationCode, "CONSUMED", quantity,
                    fromReservedBucket ? "RESERVED" : "AVAILABLE", refDocType, performedBy
            );

            emitInventoryEvent(tenantId, warehouseId, "INVENTORY_CONSUMED", saved,
                    locationCode, "CONSUMED", quantity);
            return saved;
        } finally {
            idempotencyService.releaseLock(tenantId, lockKey);
        }
    }

    public SkuAvailabilitySummary getSkuSummary(String skuCode) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        List<InventoryBalance> rows = balanceRepository.findByTenantIdAndWarehouseIdAndSkuCode(tenantId, warehouseId, skuCode);

        double onHand = rows.stream().mapToDouble(b -> b.getOnHandQty() != null ? b.getOnHandQty() : 0.0).sum();
        double avail = rows.stream().mapToDouble(b -> b.getAvailableQty() != null ? b.getAvailableQty() : 0.0).sum();
        double res = rows.stream().mapToDouble(b -> b.getReservedQty() != null ? b.getReservedQty() : 0.0).sum();
        double blk = rows.stream().mapToDouble(b -> b.getBlockedQty() != null ? b.getBlockedQty() : 0.0).sum();
        double transit = rows.stream().mapToDouble(b -> b.getInTransitQty() != null ? b.getInTransitQty() : 0.0).sum();
        int locations = (int) rows.stream().filter(b -> b.getOnHandQty() > 0).map(InventoryBalance::getLocationCode).distinct().count();
        int lpns = (int) rows.stream().filter(b -> b.getOnHandQty() > 0).map(InventoryBalance::getLpn).distinct().count();

        return SkuAvailabilitySummary.builder()
                .tenantId(tenantId)
                .warehouseId(warehouseId)
                .skuCode(skuCode)
                .totalOnHandQty(onHand)
                .totalAvailableQty(avail)
                .totalReservedQty(res)
                .totalBlockedQty(blk)
                .totalInTransitQty(transit)
                .activeLocationCount(locations)
                .activeLpnCount(lpns)
                .build();
    }

    public List<InventoryBalance> queryBalances(String skuCode, String locationCode, String lpn) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (skuCode != null && !skuCode.isBlank()) {
            return balanceRepository.findByTenantIdAndWarehouseIdAndSkuCode(tenantId, warehouseId, skuCode);
        }
        if (locationCode != null && !locationCode.isBlank()) {
            return balanceRepository.findByTenantIdAndWarehouseIdAndLocationCode(tenantId, warehouseId, locationCode);
        }
        if (lpn != null && !lpn.isBlank()) {
            return balanceRepository.findByTenantIdAndWarehouseIdAndLpn(tenantId, warehouseId, lpn);
        }
        return balanceRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    public List<InventoryBalance> findAllocationCandidates(String skuCode, String strategy) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if ("FEFO".equalsIgnoreCase(strategy)) {
            return balanceRepository
                    .findByTenantIdAndWarehouseIdAndSkuCodeAndAvailableQtyGreaterThanOrderByExpiryDateAscCreatedAtAsc(
                            tenantId, warehouseId, skuCode, 0.0);
        }
        return balanceRepository
                .findByTenantIdAndWarehouseIdAndSkuCodeAndAvailableQtyGreaterThanOrderByCreatedAtAsc(
                        tenantId, warehouseId, skuCode, 0.0);
    }

    public List<InventoryTransaction> queryLedger(String skuCode, String lpn) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (skuCode != null && !skuCode.isBlank()) {
            return transactionRepository.findByTenantIdAndWarehouseIdAndSkuCodeOrderByOccurredAtDesc(
                    tenantId, warehouseId, skuCode);
        }
        if (lpn != null && !lpn.isBlank()) {
            return transactionRepository.findByTenantIdAndWarehouseIdAndLpnOrderByOccurredAtDesc(
                    tenantId, warehouseId, lpn);
        }
        return transactionRepository.findByTenantIdAndWarehouseIdOrderByOccurredAtDesc(tenantId, warehouseId);
    }

    private InventoryBalance getOrCreateBalance(
            String tenantId, String warehouseId, String locationCode, String lpn,
            String skuCode, String uom, String lotNumber, LocalDate expiryDate) {

        return balanceRepository
                .findByTenantIdAndWarehouseIdAndLocationCodeAndLpnAndSkuCodeAndLotNumber(
                        tenantId, warehouseId, locationCode, lpn, skuCode, lotNumber)
                .orElseGet(() -> {
                    InventoryBalance b = new InventoryBalance();
                    b.setTenantId(tenantId);
                    b.setWarehouseId(warehouseId);
                    b.setLocationCode(locationCode);
                    b.setLpn(lpn);
                    b.setSkuCode(skuCode);
                    b.setUom(uom != null ? uom : "EACH");
                    b.setLotNumber(lotNumber);
                    b.setExpiryDate(expiryDate);
                    b.setOnHandQty(0.0);
                    b.setAvailableQty(0.0);
                    b.setReservedQty(0.0);
                    b.setBlockedQty(0.0);
                    b.setInTransitQty(0.0);
                    return b;
                });
    }

    private void recordLedger(
            String tenantId, String warehouseId, String txnType, String refDocType, String refDocNumber,
            String skuCode, String uom, String lpn, String lotNumber,
            String fromLoc, String toLoc, double qty, String bucket, String reason, String performedBy) {

        InventoryTransaction txn = new InventoryTransaction();
        txn.setTenantId(tenantId);
        txn.setWarehouseId(warehouseId);
        txn.setTransactionNumber("TXN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        txn.setTransactionType(txnType);
        txn.setReferenceDocumentType(refDocType);
        txn.setReferenceDocumentNumber(refDocNumber);
        txn.setSkuCode(skuCode);
        txn.setUom(uom);
        txn.setLpn(lpn);
        txn.setLotNumber(lotNumber);
        txn.setFromLocationCode(fromLoc);
        txn.setToLocationCode(toLoc);
        txn.setQuantity(qty);
        txn.setBucketAffected(bucket);
        txn.setReasonCode(reason);
        txn.setPerformedBy(performedBy != null ? performedBy : "SYSTEM");
        txn.setOccurredAt(Instant.now());
        transactionRepository.save(txn);
    }

    private void emitInventoryEvent(
            String tenantId, String warehouseId, String eventType, InventoryBalance bal,
            String fromLoc, String toLoc, double qty) {

        outboxPublisher.recordEvent(
                tenantId,
                "InventoryBalance",
                bal.getId(),
                eventType,
                INVENTORY_MOVEMENTS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("skuCode", bal.getSkuCode()),
                        Map.entry("lpn", bal.getLpn()),
                        Map.entry("lotNumber", bal.getLotNumber()),
                        Map.entry("fromLocationCode", String.valueOf(fromLoc)),
                        Map.entry("toLocationCode", String.valueOf(toLoc)),
                        Map.entry("quantity", qty),
                        Map.entry("onHandQty", bal.getOnHandQty()),
                        Map.entry("availableQty", bal.getAvailableQty()),
                        Map.entry("reservedQty", bal.getReservedQty()),
                        Map.entry("blockedQty", bal.getBlockedQty())
                )
        );
    }

    private void acquireSkuLock(String tenantId, String lockKey) {
        if (!idempotencyService.acquireLock(tenantId, lockKey, LOCK_TTL)) {
            throw new IllegalStateException("Concurrent inventory update in progress for " + lockKey + "; retry shortly");
        }
    }

    private String normalizeLot(String lot) {
        return (lot == null || lot.isBlank() || "null".equalsIgnoreCase(lot)) ? "NONE" : lot.trim();
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }

    /**
     * Applies a supervisor-approved Cycle Count variance (positive gain or negative shrinkage)
     * to InventoryBalance and appends an immutable CYCLE_COUNT transaction ledger entry.
     */
    @Transactional
    public InventoryBalance applyCycleCountAdjustment(
            String countNumber,
            String locationCode,
            String lpn,
            String skuCode,
            String uom,
            String lotNumber,
            double varianceQty,
            String reasonCode,
            String approvedBy) {

        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        String normalizedLot = normalizeLot(lotNumber);
        String lockKey = "sku:" + skuCode;

        if (Math.abs(varianceQty) < 0.0001) {
            return getOrCreateBalance(tenantId, warehouseId, locationCode, lpn, skuCode, uom, normalizedLot, null);
        }

        acquireSkuLock(tenantId, lockKey);
        try {
            InventoryBalance balance = getOrCreateBalance(
                    tenantId, warehouseId, locationCode, lpn, skuCode, uom, normalizedLot, null);

            double currentAvail = balance.getAvailableQty() != null ? balance.getAvailableQty() : 0.0;
            double updatedAvail = currentAvail + varianceQty;
            if (updatedAvail < -0.001) {
                throw new IllegalStateException(String.format(
                        "Cycle count negative variance (%.2f) exceeds availableQty (%.2f) at bin %s LPN %s",
                        varianceQty, currentAvail, locationCode, lpn
                ));
            }

            balance.setAvailableQty(Math.max(0.0, Math.round(updatedAvail * 1000.0) / 1000.0));
            balance.setLastMovementAt(Instant.now());
            balance.recalculateOnHand();
            InventoryBalance saved = balanceRepository.save(balance);

            recordLedger(
                    tenantId,
                    warehouseId,
                    "CYCLE_COUNT",
                    "CYCLE_COUNT_ORDER",
                    countNumber,
                    skuCode,
                    saved.getUom(),
                    lpn,
                    normalizedLot,
                    varianceQty < 0 ? locationCode : "CYCLE_COUNT_GAIN",
                    varianceQty > 0 ? locationCode : "CYCLE_COUNT_LOSS",
                    Math.abs(varianceQty),
                    "AVAILABLE",
                    reasonCode != null && !reasonCode.isBlank() ? reasonCode : "CYCLE_COUNT_VARIANCE",
                    approvedBy
            );

            emitInventoryEvent(
                    tenantId,
                    warehouseId,
                    "INVENTORY_ADJUSTED",
                    saved,
                    locationCode,
                    locationCode,
                    varianceQty
            );
            return saved;
        } finally {
            idempotencyService.releaseLock(tenantId, lockKey);
        }
    }

    /**
     * Applies a reconciled Stock Take (Full Physical Inventory) variance—including newly discovered
     * unrecorded stock—to InventoryBalance and appends an immutable STOCK_TAKE ledger entry.
     */
    @Transactional
    public InventoryBalance applyStockTakeAdjustment(
            String campaignNumber,
            String locationCode,
            String lpn,
            String skuCode,
            String uom,
            String lotNumber,
            double varianceQty,
            String reasonCode,
            String approvedBy) {

        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        String normalizedLot = normalizeLot(lotNumber);
        String lockKey = "sku:" + skuCode;

        if (Math.abs(varianceQty) < 0.0001) {
            return getOrCreateBalance(tenantId, warehouseId, locationCode, lpn, skuCode, uom, normalizedLot, null);
        }

        acquireSkuLock(tenantId, lockKey);
        try {
            InventoryBalance balance = getOrCreateBalance(
                    tenantId, warehouseId, locationCode, lpn, skuCode, uom, normalizedLot, null);

            double currentAvail = balance.getAvailableQty() != null ? balance.getAvailableQty() : 0.0;
            double updatedAvail = currentAvail + varianceQty;
            if (updatedAvail < -0.001) {
                throw new IllegalStateException(String.format(
                        "Stock take negative variance (%.2f) exceeds availableQty (%.2f) at bin %s LPN %s",
                        varianceQty, currentAvail, locationCode, lpn
                ));
            }

            balance.setAvailableQty(Math.max(0.0, Math.round(updatedAvail * 1000.0) / 1000.0));
            balance.setLastMovementAt(Instant.now());
            balance.recalculateOnHand();
            InventoryBalance saved = balanceRepository.save(balance);

            recordLedger(
                    tenantId,
                    warehouseId,
                    "STOCK_TAKE",
                    "STOCK_TAKE_CAMPAIGN",
                    campaignNumber,
                    skuCode,
                    saved.getUom(),
                    lpn,
                    normalizedLot,
                    varianceQty < 0 ? locationCode : "STOCK_TAKE_GAIN",
                    varianceQty > 0 ? locationCode : "STOCK_TAKE_LOSS",
                    Math.abs(varianceQty),
                    "AVAILABLE",
                    reasonCode != null && !reasonCode.isBlank() ? reasonCode : "STOCK_TAKE_RECONCILIATION",
                    approvedBy
            );

            emitInventoryEvent(
                    tenantId,
                    warehouseId,
                    "STOCK_TAKE_ADJUSTMENT_POSTED",
                    saved,
                    locationCode,
                    locationCode,
                    varianceQty
            );
            return saved;
        } finally {
            idempotencyService.releaseLock(tenantId, lockKey);
        }
    }

    /**
     * Dispatches available stock from the origin warehouse into the inTransitQty bucket
     * for an Inter-Warehouse Stock Transfer.
     */
    @Transactional
    public InventoryBalance dispatchInterWarehouseStock(
            String transferNumber,
            String sourceLocationCode,
            String sourceLpn,
            String skuCode,
            String lotNumber,
            double quantity,
            String destinationWarehouseId,
            String performedBy) {

        String tenantId = TenantContext.getTenantId();
        String sourceWarehouseId = requireWarehouseId();
        String normalizedLot = normalizeLot(lotNumber);
        String lockKey = "sku:" + skuCode;

        acquireSkuLock(tenantId, lockKey);
        try {
            InventoryBalance source = balanceRepository
                    .findByTenantIdAndWarehouseIdAndLocationCodeAndLpnAndSkuCodeAndLotNumber(
                            tenantId, sourceWarehouseId, sourceLocationCode, sourceLpn, skuCode, normalizedLot)
                    .orElseThrow(() -> new IllegalArgumentException(String.format(
                            "Source stock not found in warehouse %s at bin=%s lpn=%s sku=%s lot=%s",
                            sourceWarehouseId, sourceLocationCode, sourceLpn, skuCode, normalizedLot
                    )));

            if (source.getAvailableQty() + 0.001 < quantity) {
                throw new IllegalStateException(String.format(
                        "Insufficient availableQty (%.2f) at %s for inter-warehouse dispatch of %.2f",
                        source.getAvailableQty(), sourceLocationCode, quantity
                ));
            }

            source.setAvailableQty(Math.max(0.0, Math.round((source.getAvailableQty() - quantity) * 1000.0) / 1000.0));
            double currentTransit = source.getInTransitQty() != null ? source.getInTransitQty() : 0.0;
            source.setInTransitQty(Math.round((currentTransit + quantity) * 1000.0) / 1000.0);
            source.setLastMovementAt(Instant.now());
            source.recalculateOnHand();
            InventoryBalance saved = balanceRepository.save(source);

            recordLedger(
                    tenantId,
                    sourceWarehouseId,
                    "IN_TRANSIT_DISPATCH",
                    "STOCK_TRANSFER_ORDER",
                    transferNumber,
                    skuCode,
                    saved.getUom(),
                    sourceLpn,
                    normalizedLot,
                    sourceLocationCode,
                    "IN_TRANSIT_TO_" + destinationWarehouseId,
                    quantity,
                    "IN_TRANSIT",
                    "INTER_WAREHOUSE_DISPATCH",
                    performedBy
            );

            emitInventoryEvent(
                    tenantId,
                    sourceWarehouseId,
                    "INVENTORY_IN_TRANSIT_DISPATCHED",
                    saved,
                    sourceLocationCode,
                    "IN_TRANSIT_TO_" + destinationWarehouseId,
                    quantity
            );
            return saved;
        } finally {
            idempotencyService.releaseLock(tenantId, lockKey);
        }
    }

    /**
     * Receives an Inter-Warehouse Stock Transfer at the destination warehouse:
     * Clears inTransitQty on the origin warehouse balance and books received good/damaged
     * quantities into the destination warehouse receiving/staging location.
     */
    @Transactional
    public InventoryBalance receiveInterWarehouseStock(
            String transferNumber,
            String sourceWarehouseId,
            String sourceLocationCode,
            String sourceLpn,
            String destinationWarehouseId,
            String destinationLocationCode,
            String destinationLpn,
            String skuCode,
            String uom,
            String lotNumber,
            LocalDate expiryDate,
            double dispatchedQty,
            double receivedGoodQty,
            double receivedDamagedQty,
            boolean holdForQc,
            String performedBy) {

        String tenantId = TenantContext.getTenantId();
        String normalizedLot = normalizeLot(lotNumber);
        String lockKey = "sku:" + skuCode;

        acquireSkuLock(tenantId, lockKey);
        try {
            // 1. Clear inTransitQty from origin warehouse balance
            balanceRepository
                    .findByTenantIdAndWarehouseIdAndLocationCodeAndLpnAndSkuCodeAndLotNumber(
                            tenantId, sourceWarehouseId, sourceLocationCode, sourceLpn, skuCode, normalizedLot)
                    .ifPresent(originBal -> {
                        double transit = originBal.getInTransitQty() != null ? originBal.getInTransitQty() : 0.0;
                        originBal.setInTransitQty(Math.max(0.0, Math.round((transit - dispatchedQty) * 1000.0) / 1000.0));
                        originBal.setLastMovementAt(Instant.now());
                        balanceRepository.save(originBal);
                    });

            // 2. Book received stock into destination warehouse balance
            String effectiveDestLpn = (destinationLpn != null && !destinationLpn.isBlank())
                    ? destinationLpn.trim()
                    : sourceLpn;

            InventoryBalance destBal = getOrCreateBalance(
                    tenantId, destinationWarehouseId, destinationLocationCode, effectiveDestLpn,
                    skuCode, uom, normalizedLot, expiryDate);

            if (receivedGoodQty > 0.0) {
                if (holdForQc) {
                    destBal.setBlockedQty(Math.round((destBal.getBlockedQty() + receivedGoodQty) * 1000.0) / 1000.0);
                    destBal.setStockStatus("QC_HOLD");
                    destBal.setHoldReason("Pending destination QC on transfer " + transferNumber);
                } else {
                    destBal.setAvailableQty(Math.round((destBal.getAvailableQty() + receivedGoodQty) * 1000.0) / 1000.0);
                    destBal.setStockStatus("AVAILABLE");
                }

                recordLedger(
                        tenantId,
                        destinationWarehouseId,
                        "IN_TRANSIT_RECEIVE",
                        "STOCK_TRANSFER_ORDER",
                        transferNumber,
                        skuCode,
                        destBal.getUom(),
                        effectiveDestLpn,
                        normalizedLot,
                        "IN_TRANSIT_FROM_" + sourceWarehouseId,
                        destinationLocationCode,
                        receivedGoodQty,
                        holdForQc ? "BLOCKED" : "AVAILABLE",
                        "INTER_WAREHOUSE_RECEIPT",
                        performedBy
                );
            }

            if (receivedDamagedQty > 0.0) {
                destBal.setBlockedQty(Math.round((destBal.getBlockedQty() + receivedDamagedQty) * 1000.0) / 1000.0);
                if (receivedGoodQty <= 0.0) {
                    destBal.setStockStatus("DAMAGED_HOLD");
                    destBal.setHoldReason("Damaged during transfer " + transferNumber);
                }

                recordLedger(
                        tenantId,
                        destinationWarehouseId,
                        "IN_TRANSIT_RECEIVE_DAMAGED",
                        "STOCK_TRANSFER_ORDER",
                        transferNumber,
                        skuCode,
                        destBal.getUom(),
                        effectiveDestLpn,
                        normalizedLot,
                        "IN_TRANSIT_FROM_" + sourceWarehouseId,
                        destinationLocationCode,
                        receivedDamagedQty,
                        "BLOCKED",
                        "DAMAGED_IN_TRANSIT",
                        performedBy
                );
            }

            destBal.setLastMovementAt(Instant.now());
            destBal.recalculateOnHand();
            InventoryBalance savedDest = balanceRepository.save(destBal);

            emitInventoryEvent(
                    tenantId,
                    destinationWarehouseId,
                    "INVENTORY_IN_TRANSIT_RECEIVED",
                    savedDest,
                    "IN_TRANSIT_FROM_" + sourceWarehouseId,
                    destinationLocationCode,
                    receivedGoodQty + receivedDamagedQty
            );
            return savedDest;
        } finally {
            idempotencyService.releaseLock(tenantId, lockKey);
        }
    }

    /**
     * Reserves available component or parent-kit stock for a Kitting / De-Kitting Work Order
     * (shifts quantity from availableQty to reservedQty).
     */
    @Transactional
    public InventoryBalance reserveForKittingWorkOrder(
            String workOrderNumber,
            String locationCode,
            String lpn,
            String skuCode,
            String lotNumber,
            double quantity,
            String performedBy) {

        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        String normalizedLot = normalizeLot(lotNumber);
        String lockKey = "sku:" + skuCode;

        acquireSkuLock(tenantId, lockKey);
        try {
            InventoryBalance balance = balanceRepository
                    .findByTenantIdAndWarehouseIdAndLocationCodeAndLpnAndSkuCodeAndLotNumber(
                            tenantId, warehouseId, locationCode, lpn, skuCode, normalizedLot)
                    .orElseThrow(() -> new IllegalArgumentException(String.format(
                            "Stock not found for kitting reservation at bin=%s lpn=%s sku=%s lot=%s",
                            locationCode, lpn, skuCode, normalizedLot
                    )));

            if (balance.getAvailableQty() + 0.001 < quantity) {
                throw new IllegalStateException(String.format(
                        "Insufficient availableQty (%.2f) at %s for kitting reservation of %.2f",
                        balance.getAvailableQty(), locationCode, quantity
                ));
            }

            balance.setAvailableQty(Math.max(0.0, Math.round((balance.getAvailableQty() - quantity) * 1000.0) / 1000.0));
            balance.setReservedQty(Math.round((balance.getReservedQty() + quantity) * 1000.0) / 1000.0);
            balance.setLastMovementAt(Instant.now());
            balance.recalculateOnHand();
            InventoryBalance saved = balanceRepository.save(balance);

            recordLedger(
                    tenantId,
                    warehouseId,
                    "KIT_RESERVE",
                    "KITTING_WORK_ORDER",
                    workOrderNumber,
                    skuCode,
                    saved.getUom(),
                    lpn,
                    normalizedLot,
                    locationCode,
                    locationCode,
                    quantity,
                    "RESERVED",
                    "KITTING_COMPONENT_ALLOCATED",
                    performedBy
            );
            return saved;
        } finally {
            idempotencyService.releaseLock(tenantId, lockKey);
        }
    }

    /**
     * Releases previously reserved kitting stock back to availableQty (used on cancellation or partial release).
     */
    @Transactional
    public InventoryBalance releaseKittingReservation(
            String workOrderNumber,
            String locationCode,
            String lpn,
            String skuCode,
            String lotNumber,
            double quantity,
            String performedBy) {

        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        String normalizedLot = normalizeLot(lotNumber);
        String lockKey = "sku:" + skuCode;

        acquireSkuLock(tenantId, lockKey);
        try {
            InventoryBalance balance = balanceRepository
                    .findByTenantIdAndWarehouseIdAndLocationCodeAndLpnAndSkuCodeAndLotNumber(
                            tenantId, warehouseId, locationCode, lpn, skuCode, normalizedLot)
                    .orElseThrow(() -> new IllegalArgumentException(String.format(
                            "Reserved kitting stock not found at bin=%s lpn=%s sku=%s lot=%s",
                            locationCode, lpn, skuCode, normalizedLot
                    )));

            double releasable = Math.min(balance.getReservedQty(), quantity);
            balance.setReservedQty(Math.max(0.0, Math.round((balance.getReservedQty() - releasable) * 1000.0) / 1000.0));
            balance.setAvailableQty(Math.round((balance.getAvailableQty() + releasable) * 1000.0) / 1000.0);
            balance.setLastMovementAt(Instant.now());
            balance.recalculateOnHand();
            InventoryBalance saved = balanceRepository.save(balance);

            recordLedger(
                    tenantId,
                    warehouseId,
                    "KIT_RESERVE_RELEASE",
                    "KITTING_WORK_ORDER",
                    workOrderNumber,
                    skuCode,
                    saved.getUom(),
                    lpn,
                    normalizedLot,
                    locationCode,
                    locationCode,
                    releasable,
                    "AVAILABLE",
                    "KITTING_RESERVATION_RELEASED",
                    performedBy
            );
            return saved;
        } finally {
            idempotencyService.releaseLock(tenantId, lockKey);
        }
    }

    /**
     * Consumes reserved components (during KIT_ASSEMBLY) or reserved parent kits (during DEKIT_DISASSEMBLY)
     * from reservedQty and recalculates onHandQty.
     */
    @Transactional
    public InventoryBalance consumeReservedKittingStock(
            String workOrderNumber,
            String locationCode,
            String lpn,
            String skuCode,
            String lotNumber,
            double quantity,
            String transactionType,
            String stationCode,
            String performedBy) {

        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        String normalizedLot = normalizeLot(lotNumber);
        String lockKey = "sku:" + skuCode;

        acquireSkuLock(tenantId, lockKey);
        try {
            InventoryBalance balance = balanceRepository
                    .findByTenantIdAndWarehouseIdAndLocationCodeAndLpnAndSkuCodeAndLotNumber(
                            tenantId, warehouseId, locationCode, lpn, skuCode, normalizedLot)
                    .orElseThrow(() -> new IllegalArgumentException(String.format(
                            "Reserved kitting stock not found for consumption at bin=%s lpn=%s sku=%s lot=%s",
                            locationCode, lpn, skuCode, normalizedLot
                    )));

            if (balance.getReservedQty() + 0.001 < quantity) {
                throw new IllegalStateException(String.format(
                        "Insufficient reservedQty (%.2f) at %s to consume %.2f for work order %s",
                        balance.getReservedQty(), locationCode, quantity, workOrderNumber
                ));
            }

            balance.setReservedQty(Math.max(0.0, Math.round((balance.getReservedQty() - quantity) * 1000.0) / 1000.0));
            balance.setLastMovementAt(Instant.now());
            balance.recalculateOnHand();
            InventoryBalance saved = balanceRepository.save(balance);

            recordLedger(
                    tenantId,
                    warehouseId,
                    transactionType,
                    "KITTING_WORK_ORDER",
                    workOrderNumber,
                    skuCode,
                    saved.getUom(),
                    lpn,
                    normalizedLot,
                    locationCode,
                    stationCode,
                    quantity,
                    "CONSUMED",
                    transactionType,
                    performedBy
            );

            emitInventoryEvent(
                    tenantId,
                    warehouseId,
                    "INVENTORY_KITTING_CONSUMED",
                    saved,
                    locationCode,
                    stationCode,
                    quantity
            );
            return saved;
        } finally {
            idempotencyService.releaseLock(tenantId, lockKey);
        }
    }

    /**
     * Books newly assembled finished kits (KIT_FINISHED_PRODUCED) or recovered de-kitted components
     * (DEKIT_COMPONENT_RETURNED) into target staging/storage InventoryBalance.
     */
    @Transactional
    public InventoryBalance produceKittingOutputStock(
            String workOrderNumber,
            String targetLocationCode,
            String targetLpn,
            String skuCode,
            String uom,
            String lotNumber,
            LocalDate expiryDate,
            double goodQty,
            double damagedQty,
            String transactionType,
            String stationCode,
            String performedBy) {

        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        String normalizedLot = normalizeLot(lotNumber);
        String lockKey = "sku:" + skuCode;

        acquireSkuLock(tenantId, lockKey);
        try {
            InventoryBalance dest = getOrCreateBalance(
                    tenantId, warehouseId, targetLocationCode, targetLpn, skuCode, uom, normalizedLot, expiryDate);

            if (goodQty > 0.0) {
                dest.setAvailableQty(Math.round((dest.getAvailableQty() + goodQty) * 1000.0) / 1000.0);
                dest.setStockStatus("AVAILABLE");
                recordLedger(
                        tenantId,
                        warehouseId,
                        transactionType,
                        "KITTING_WORK_ORDER",
                        workOrderNumber,
                        skuCode,
                        dest.getUom(),
                        targetLpn,
                        normalizedLot,
                        stationCode,
                        targetLocationCode,
                        goodQty,
                        "AVAILABLE",
                        transactionType,
                        performedBy
                );
            }

            if (damagedQty > 0.0) {
                dest.setBlockedQty(Math.round((dest.getBlockedQty() + damagedQty) * 1000.0) / 1000.0);
                if (goodQty <= 0.0) {
                    dest.setStockStatus("DAMAGED_HOLD");
                    dest.setHoldReason("Damaged during de-kitting work order " + workOrderNumber);
                }
                recordLedger(
                        tenantId,
                        warehouseId,
                        "DEKIT_COMPONENT_DAMAGED",
                        "KITTING_WORK_ORDER",
                        workOrderNumber,
                        skuCode,
                        dest.getUom(),
                        targetLpn,
                        normalizedLot,
                        stationCode,
                        targetLocationCode,
                        damagedQty,
                        "BLOCKED",
                        "DEKIT_DAMAGED_RECOVERY",
                        performedBy
                );
            }

            dest.setLastMovementAt(Instant.now());
            dest.recalculateOnHand();
            InventoryBalance saved = balanceRepository.save(dest);

            emitInventoryEvent(
                    tenantId,
                    warehouseId,
                    "INVENTORY_KITTING_PRODUCED",
                    saved,
                    stationCode,
                    targetLocationCode,
                    goodQty + damagedQty
            );
            return saved;
        } finally {
            idempotencyService.releaseLock(tenantId, lockKey);
        }
    }

    /**
     * Stamps or updates 15-Lottable attributes (lottable01 .. lottable15) on an existing InventoryBalance.
     */
    @Transactional
    public InventoryBalance updateBalanceLottables(
            String locationCode,
            String lpn,
            String skuCode,
            String lotNumber,
            Map<String, Object> incomingLottables) {

        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        String normalizedLot = normalizeLot(lotNumber);
        String lockKey = "sku:" + skuCode;

        acquireSkuLock(tenantId, lockKey);
        try {
            InventoryBalance bal = balanceRepository
                    .findByTenantIdAndWarehouseIdAndLocationCodeAndLpnAndSkuCodeAndLotNumber(
                            tenantId, warehouseId, locationCode, lpn, skuCode, normalizedLot)
                    .orElseThrow(() -> new IllegalArgumentException(String.format(
                            "Inventory balance not found at bin=%s lpn=%s sku=%s lot=%s",
                            locationCode, lpn, skuCode, normalizedLot)));

            if (incomingLottables != null && !incomingLottables.isEmpty()) {
                if (bal.getLottables() == null) {
                    bal.setLottables(new LinkedHashMap<>());
                }
                bal.getLottables().putAll(incomingLottables);
            }

            bal.setLastMovementAt(Instant.now());
            InventoryBalance saved = balanceRepository.save(bal);

            emitInventoryEvent(tenantId, warehouseId, "INVENTORY_LOTTABLE_UPDATED", saved,
                    locationCode, locationCode, saved.getOnHandQty());
            return saved;
        } finally {
            idempotencyService.releaseLock(tenantId, lockKey);
        }
    }
}