package com.wms.inventory.kitting.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.inventory.kitting.dto.CompleteKittingWorkOrderRequest;
import com.wms.inventory.kitting.dto.CompleteKittingWorkOrderRequest.DeKitComponentRecoveryInput;
import com.wms.inventory.kitting.dto.CreateKitBomRequest;
import com.wms.inventory.kitting.dto.CreateKittingWorkOrderRequest;
import com.wms.inventory.kitting.dto.KitAvailabilityCheckDto;
import com.wms.inventory.kitting.dto.KitAvailabilityCheckDto.ComponentAvailabilityLine;
import com.wms.inventory.kitting.model.KitBillOfMaterials;
import com.wms.inventory.kitting.model.KitBomComponent;
import com.wms.inventory.kitting.model.KittingWorkOrder;
import com.wms.inventory.kitting.model.WorkOrderComponentAllocation;
import com.wms.inventory.kitting.repository.KitBillOfMaterialsRepository;
import com.wms.inventory.kitting.repository.KittingWorkOrderRepository;
import com.wms.inventory.stock.model.InventoryBalance;
import com.wms.inventory.stock.repository.InventoryBalanceRepository;
import com.wms.inventory.stock.service.InventoryManagementService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class KittingAssemblyService {

    private static final String INVENTORY_MOVEMENTS_TOPIC = "wms.inventory.movements";
    private static final String INBOUND_EVENTS_TOPIC = "wms.inbound.events";

    private final KitBillOfMaterialsRepository bomRepository;
    private final KittingWorkOrderRepository workOrderRepository;
    private final InventoryBalanceRepository balanceRepository;
    private final InventoryManagementService inventoryService;
    private final OutboxPublisher outboxPublisher;

    // --- Bill of Materials (BOM) Recipe Management ---

    @Transactional
    public KitBillOfMaterials createBom(CreateKitBomRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String bomCode = (req.getBomCode() != null && !req.getBomCode().isBlank())
                ? req.getBomCode().trim().toUpperCase()
                : "BOM-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        bomRepository.findByTenantIdAndWarehouseIdAndBomCode(tenantId, warehouseId, bomCode)
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("BOM recipe already exists: " + bomCode);
                });

        Set<Integer> seenLines = new HashSet<>();
        for (KitBomComponent comp : req.getComponents()) {
            if (!seenLines.add(comp.getLineNumber())) {
                throw new IllegalArgumentException("Duplicate component lineNumber " + comp.getLineNumber() + " on BOM " + bomCode);
            }
            comp.setComponentSkuCode(comp.getComponentSkuCode().trim());
            comp.setUom(comp.getUom().trim().toUpperCase());
        }

        KitBillOfMaterials bom = new KitBillOfMaterials();
        bom.setTenantId(tenantId);
        bom.setWarehouseId(warehouseId);
        bom.setBomCode(bomCode);
        bom.setKitSkuCode(req.getKitSkuCode().trim());
        bom.setKitDescription(req.getKitDescription().trim());
        bom.setKitUom(req.getKitUom() != null && !req.getKitUom().isBlank() ? req.getKitUom().trim().toUpperCase() : "KIT");
        bom.setOwnerCustomerCode(req.getOwnerCustomerCode());
        bom.setAssemblyType(req.getAssemblyType() != null ? req.getAssemblyType().trim().toUpperCase() : "BUNDLE_KIT");
        bom.setYieldQuantity(req.getYieldQuantity() != null && req.getYieldQuantity() > 0.0 ? req.getYieldQuantity() : 1.0);
        bom.setDefaultAssemblyStationCode(req.getDefaultAssemblyStationCode() != null
                ? req.getDefaultAssemblyStationCode().trim().toUpperCase()
                : "KIT-STN-01");
        bom.setEstimatedMinutesPerKit(req.getEstimatedMinutesPerKit() != null ? req.getEstimatedMinutesPerKit() : 5.0);
        bom.setStandardLaborCostPerKit(req.getStandardLaborCostPerKit() != null ? req.getStandardLaborCostPerKit() : 25.0);
        bom.setCurrency(req.getCurrency() != null ? req.getCurrency() : "INR");
        bom.setAllowSubstituteComponents(req.isAllowSubstituteComponents());
        bom.setAutoDeKitAllowed(req.isAutoDeKitAllowed());
        bom.setStatus("ACTIVE");
        bom.setComponents(req.getComponents());
        bom.setCustomAttributes(req.getCustomAttributes());

        return bomRepository.save(bom);
    }

    public List<KitBillOfMaterials> listBoms(String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return bomRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.trim().toUpperCase());
        }
        return bomRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    public KitBillOfMaterials getBomByCode(String bomCode) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return bomRepository.findByTenantIdAndWarehouseIdAndBomCode(tenantId, warehouseId, bomCode.trim().toUpperCase())
                .orElseThrow(() -> new IllegalArgumentException("BOM recipe not found: " + bomCode));
    }

    // --- Real-Time Kit ATP (Available-to-Promise) Buildable Capacity Check ---

    public KitAvailabilityCheckDto checkKitAvailability(String bomCodeOrKitSku, double requestedKitQty) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        KitBillOfMaterials bom = resolveActiveBom(tenantId, warehouseId, bomCodeOrKitSku, null);
        double yieldQty = bom.getYieldQuantity() != null && bom.getYieldQuantity() > 0.0 ? bom.getYieldQuantity() : 1.0;

        List<ComponentAvailabilityLine> lines = new ArrayList<>();
        double minBuildableKits = Double.MAX_VALUE;
        String bottleneckSku = null;

        for (KitBomComponent comp : bom.getComponents()) {
            double scrapFactor = 1.0 + ((comp.getScrapAllowancePct() != null ? comp.getScrapAllowancePct() : 0.0) / 100.0);
            double qtyPerSingleKit = (comp.getQuantityPerBatch() / yieldQty) * scrapFactor;
            double requiredTotal = round3(qtyPerSingleKit * requestedKitQty);

            List<String> candidateSkus = new ArrayList<>();
            candidateSkus.add(comp.getComponentSkuCode());
            if (bom.isAllowSubstituteComponents() && comp.getSubstituteSkuCodes() != null) {
                candidateSkus.addAll(comp.getSubstituteSkuCodes());
            }

            double availTotal = 0.0;
            for (String sku : candidateSkus) {
                availTotal += balanceRepository.findByTenantIdAndWarehouseIdAndSkuCode(tenantId, warehouseId, sku)
                        .stream()
                        .filter(b -> "AVAILABLE".equalsIgnoreCase(b.getStockStatus()))
                        .mapToDouble(b -> b.getAvailableQty() != null ? b.getAvailableQty() : 0.0)
                        .sum();
            }
            availTotal = round3(availTotal);

            double maxForThisComp = qtyPerSingleKit > 0.0
                    ? Math.floor((availTotal / qtyPerSingleKit) * 1000.0) / 1000.0
                    : requestedKitQty;

            if (!comp.isOptionalComponent() && maxForThisComp < minBuildableKits) {
                minBuildableKits = maxForThisComp;
                bottleneckSku = comp.getComponentSkuCode();
            }

            double shortage = Math.max(0.0, round3(requiredTotal - availTotal));
            lines.add(ComponentAvailabilityLine.builder()
                    .lineNumber(comp.getLineNumber())
                    .componentSkuCode(comp.getComponentSkuCode())
                    .componentDescription(comp.getComponentDescription())
                    .uom(comp.getUom())
                    .requiredForRequestedKits(requiredTotal)
                    .availableInWarehouse(availTotal)
                    .shortageQty(shortage)
                    .maxKitsSupportedByComponent(maxForThisComp)
                    .build());
        }

        double effectiveMax = (minBuildableKits == Double.MAX_VALUE) ? requestedKitQty : Math.max(0.0, minBuildableKits);

        return KitAvailabilityCheckDto.builder()
                .bomCode(bom.getBomCode())
                .kitSkuCode(bom.getKitSkuCode())
                .kitDescription(bom.getKitDescription())
                .requestedKitQuantity(requestedKitQty)
                .maxBuildableKits(effectiveMax)
                .canFulfillRequestedQuantity(effectiveMax + 0.001 >= requestedKitQty)
                .bottleneckComponentSku(effectiveMax + 0.001 < requestedKitQty ? bottleneckSku : null)
                .components(lines)
                .build();
    }

    // --- Kitting & De-Kitting Work Order Creation + FEFO Component Reservation ---

    @Transactional
    public KittingWorkOrder createWorkOrder(CreateKittingWorkOrderRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String woType = (req.getWorkOrderType() != null && !req.getWorkOrderType().isBlank())
                ? req.getWorkOrderType().trim().toUpperCase()
                : "KIT_ASSEMBLY";

        if (!"KIT_ASSEMBLY".equals(woType) && !"DEKIT_DISASSEMBLY".equals(woType)) {
            throw new IllegalArgumentException("workOrderType must be KIT_ASSEMBLY or DEKIT_DISASSEMBLY");
        }

        KitBillOfMaterials bom = resolveActiveBom(tenantId, warehouseId, req.getBomCode(), req.getKitSkuCode());
        if ("DEKIT_DISASSEMBLY".equals(woType) && !bom.isAutoDeKitAllowed()) {
            throw new IllegalStateException("Reverse de-kitting is disabled on BOM " + bom.getBomCode());
        }

        String woNumber = (req.getWorkOrderNumber() != null && !req.getWorkOrderNumber().isBlank())
                ? req.getWorkOrderNumber().trim().toUpperCase()
                : "KWO-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        workOrderRepository.findByTenantIdAndWarehouseIdAndWorkOrderNumber(tenantId, warehouseId, woNumber)
                .ifPresent(dup -> {
                    throw new IllegalArgumentException("Kitting work order already exists: " + woNumber);
                });

        double plannedQty = req.getPlannedKitQuantity();
        double yieldQty = bom.getYieldQuantity() != null && bom.getYieldQuantity() > 0.0 ? bom.getYieldQuantity() : 1.0;

        KittingWorkOrder wo = new KittingWorkOrder();
        wo.setTenantId(tenantId);
        wo.setWarehouseId(warehouseId);
        wo.setWorkOrderNumber(woNumber);
        wo.setWorkOrderType(woType);
        wo.setBomCode(bom.getBomCode());
        wo.setKitSkuCode(bom.getKitSkuCode());
        wo.setKitDescription(bom.getKitDescription());
        wo.setKitUom(bom.getKitUom());
        wo.setOwnerCustomerCode(bom.getOwnerCustomerCode());
        wo.setLinkedSalesOrderNumber(req.getLinkedSalesOrderNumber());
        wo.setPriority(req.getPriority() != null ? req.getPriority().trim().toUpperCase() : "NORMAL");
        wo.setPlannedKitQuantity(plannedQty);
        wo.setAssemblyStationCode(req.getAssemblyStationCode() != null && !req.getAssemblyStationCode().isBlank()
                ? req.getAssemblyStationCode().trim().toUpperCase()
                : bom.getDefaultAssemblyStationCode());
        wo.setTargetOutputLocationCode(req.getTargetOutputLocationCode() != null && !req.getTargetOutputLocationCode().isBlank()
                ? req.getTargetOutputLocationCode().trim()
                : "STAGE-KIT-01");
        wo.setOutputKitLpn(req.getOutputKitLpn() != null && !req.getOutputKitLpn().isBlank()
                ? req.getOutputKitLpn().trim()
                : "LPN-KIT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        wo.setOutputKitLotNumber(req.getOutputKitLotNumber() != null && !req.getOutputKitLotNumber().isBlank()
                ? req.getOutputKitLotNumber().trim()
                : "KLOT-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase());
        wo.setTriggerPutawayTask(req.isTriggerPutawayTask());
        wo.setEstimatedLaborCost(Math.round((plannedQty * (bom.getStandardLaborCostPerKit() != null ? bom.getStandardLaborCostPerKit() : 0.0)) * 100.0) / 100.0);
        wo.setCurrency(bom.getCurrency());
        wo.setCreatedByOperatorId(req.getOperatorId());
        wo.setAssignedOperatorId(req.getAssignedOperatorId() != null ? req.getAssignedOperatorId() : req.getOperatorId());
        wo.setRemarks(req.getRemarks());
        wo.setCustomAttributes(req.getCustomAttributes());

        List<WorkOrderComponentAllocation> allocations = new ArrayList<>();

        if ("KIT_ASSEMBLY".equals(woType)) {
            // Reserve child components using FEFO/FIFO across warehouse bins
            for (KitBomComponent comp : bom.getComponents()) {
                double scrapFactor = 1.0 + ((comp.getScrapAllowancePct() != null ? comp.getScrapAllowancePct() : 0.0) / 100.0);
                double neededQty = round3((comp.getQuantityPerBatch() / yieldQty) * scrapFactor * plannedQty);
                double remainingToAllocate = neededQty;

                List<String> candidateSkus = new ArrayList<>();
                candidateSkus.add(comp.getComponentSkuCode());
                if (bom.isAllowSubstituteComponents() && comp.getSubstituteSkuCodes() != null) {
                    candidateSkus.addAll(comp.getSubstituteSkuCodes());
                }

                List<InventoryBalance> fefoBalances = candidateSkus.stream()
                        .flatMap(sku -> balanceRepository.findByTenantIdAndWarehouseIdAndSkuCode(tenantId, warehouseId, sku).stream())
                        .filter(b -> "AVAILABLE".equalsIgnoreCase(b.getStockStatus()))
                        .filter(b -> b.getAvailableQty() != null && b.getAvailableQty() > 0.0)
                        .sorted(Comparator
                                .comparing(InventoryBalance::getExpiryDate, Comparator.nullsLast(Comparator.naturalOrder()))
                                .thenComparing(InventoryBalance::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())))
                        .toList();

                for (InventoryBalance bal : fefoBalances) {
                    if (remainingToAllocate <= 0.0001) {
                        break;
                    }
                    double allocQty = Math.min(bal.getAvailableQty(), remainingToAllocate);
                    inventoryService.reserveForKittingWorkOrder(
                            woNumber,
                            bal.getLocationCode(),
                            bal.getLpn(),
                            bal.getSkuCode(),
                            bal.getLotNumber(),
                            allocQty,
                            req.getOperatorId()
                    );

                    allocations.add(WorkOrderComponentAllocation.builder()
                            .lineNumber(comp.getLineNumber())
                            .componentSkuCode(bal.getSkuCode())
                            .componentDescription(comp.getComponentDescription())
                            .uom(comp.getUom())
                            .sourceLocationCode(bal.getLocationCode())
                            .sourceLpn(bal.getLpn())
                            .lotNumber(bal.getLotNumber())
                            .expiryDate(bal.getExpiryDate())
                            .requiredQty(neededQty)
                            .allocatedQty(round3(allocQty))
                            .allocationStatus("ALLOCATED")
                            .build());

                    remainingToAllocate = round3(remainingToAllocate - allocQty);
                }

                if (remainingToAllocate > 0.001 && !comp.isOptionalComponent()) {
                    throw new IllegalStateException(String.format(
                            "Insufficient available stock for component %s on BOM %s: short by %.2f %s",
                            comp.getComponentSkuCode(), bom.getBomCode(), remainingToAllocate, comp.getUom()
                    ));
                }
            }

            // Inherit earliest component expiry date onto the assembled finished kit
            LocalDate earliestCompExpiry = allocations.stream()
                    .map(WorkOrderComponentAllocation::getExpiryDate)
                    .filter(Objects::nonNull)
                    .min(LocalDate::compareTo)
                    .orElse(null);
            wo.setOutputKitExpiryDate(earliestCompExpiry);

        } else {
            // DEKIT_DISASSEMBLY: Reserve the parent kit stock to be disassembled
            List<InventoryBalance> kitBalances = balanceRepository
                    .findByTenantIdAndWarehouseIdAndSkuCode(tenantId, warehouseId, bom.getKitSkuCode())
                    .stream()
                    .filter(b -> "AVAILABLE".equalsIgnoreCase(b.getStockStatus()))
                    .filter(b -> b.getAvailableQty() != null && b.getAvailableQty() >= plannedQty - 0.001)
                    .filter(b -> req.getSourceKitLocationCode() == null || req.getSourceKitLocationCode().isBlank()
                            || req.getSourceKitLocationCode().equalsIgnoreCase(b.getLocationCode()))
                    .filter(b -> req.getSourceKitLpn() == null || req.getSourceKitLpn().isBlank()
                            || req.getSourceKitLpn().equalsIgnoreCase(b.getLpn()))
                    .toList();

            if (kitBalances.isEmpty()) {
                throw new IllegalStateException(String.format(
                        "No AVAILABLE balance with %.2f units of parent kit %s found for de-kitting",
                        plannedQty, bom.getKitSkuCode()
                ));
            }

            InventoryBalance targetKitBal = kitBalances.getFirst();
            inventoryService.reserveForKittingWorkOrder(
                    woNumber,
                    targetKitBal.getLocationCode(),
                    targetKitBal.getLpn(),
                    targetKitBal.getSkuCode(),
                    targetKitBal.getLotNumber(),
                    plannedQty,
                    req.getOperatorId()
            );

            wo.setSourceKitLocationCode(targetKitBal.getLocationCode());
            wo.setSourceKitLpn(targetKitBal.getLpn());
            wo.setSourceKitLotNumber(targetKitBal.getLotNumber());
            wo.setOutputKitExpiryDate(targetKitBal.getExpiryDate());

            // Pre-populate expected child component recovery lines
            for (KitBomComponent comp : bom.getComponents()) {
                double expectedRecoveryQty = round3((comp.getQuantityPerBatch() / yieldQty) * plannedQty);
                allocations.add(WorkOrderComponentAllocation.builder()
                        .lineNumber(comp.getLineNumber())
                        .componentSkuCode(comp.getComponentSkuCode())
                        .componentDescription(comp.getComponentDescription())
                        .uom(comp.getUom())
                        .sourceLocationCode(wo.getTargetOutputLocationCode())
                        .sourceLpn("LPN-DEKIT-" + woNumber + "-L" + comp.getLineNumber())
                        .lotNumber(targetKitBal.getLotNumber())
                        .expiryDate(targetKitBal.getExpiryDate())
                        .requiredQty(expectedRecoveryQty)
                        .allocatedQty(expectedRecoveryQty)
                        .allocationStatus("ALLOCATED")
                        .build());
            }
        }

        wo.setComponentAllocations(allocations);
        wo.setStatus("COMPONENTS_ALLOCATED");
        KittingWorkOrder saved = workOrderRepository.save(wo);

        outboxPublisher.recordEvent(
                tenantId,
                "KittingWorkOrder",
                saved.getId(),
                "KITTING_WORK_ORDER_ALLOCATED",
                INVENTORY_MOVEMENTS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("workOrderNumber", saved.getWorkOrderNumber()),
                        Map.entry("workOrderType", saved.getWorkOrderType()),
                        Map.entry("bomCode", saved.getBomCode()),
                        Map.entry("kitSkuCode", saved.getKitSkuCode()),
                        Map.entry("plannedKitQuantity", saved.getPlannedKitQuantity()),
                        Map.entry("assemblyStationCode", saved.getAssemblyStationCode())
                )
        );
        return saved;
    }

    @Transactional
    public KittingWorkOrder startWorkOrder(String workOrderNumber, String operatorId) {
        KittingWorkOrder wo = getWorkOrderByNumber(workOrderNumber);
        if (!"COMPONENTS_ALLOCATED".equals(wo.getStatus())) {
            throw new IllegalStateException("Work order must be COMPONENTS_ALLOCATED to start. Current: " + wo.getStatus());
        }
        wo.setStartedAt(Instant.now());
        if (operatorId != null && !operatorId.isBlank()) {
            wo.setAssignedOperatorId(operatorId.trim());
        }
        wo.setStatus("IN_PROGRESS");
        return workOrderRepository.save(wo);
    }

    /**
     * Completes a Kitting or De-Kitting Work Order:
     * - KIT_ASSEMBLY: consumes reserved child components, mints finished kit LPN in targetOutputLocationCode,
     *   and optionally emits PUTAWAY_ELIGIBLE so Module 09 routes the finished kit pallet/tote into storage.
     * - DEKIT_DISASSEMBLY: consumes reserved parent kit LPN and returns individual recovered components into stock.
     */
    @Transactional
    public KittingWorkOrder completeWorkOrder(String workOrderNumber, CompleteKittingWorkOrderRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        KittingWorkOrder wo = getWorkOrderByNumber(workOrderNumber);
        if ("COMPLETED".equals(wo.getStatus()) || "CANCELLED".equals(wo.getStatus())) {
            throw new IllegalStateException("Work order is already closed with status: " + wo.getStatus());
        }

        double goodKits = (req.getActualGoodKitQuantity() != null && req.getActualGoodKitQuantity() > 0.0)
                ? req.getActualGoodKitQuantity()
                : wo.getPlannedKitQuantity();
        double scrapKits = req.getScrapKitQuantity() != null ? req.getScrapKitQuantity() : 0.0;

        if (req.getTargetOutputLocationCode() != null && !req.getTargetOutputLocationCode().isBlank()) {
            wo.setTargetOutputLocationCode(req.getTargetOutputLocationCode().trim());
        }
        if (req.getOutputKitLpn() != null && !req.getOutputKitLpn().isBlank()) {
            wo.setOutputKitLpn(req.getOutputKitLpn().trim());
        }
        if (req.getRemarks() != null) {
            wo.setRemarks(req.getRemarks());
        }

        Instant now = Instant.now();
        if (wo.getStartedAt() == null) {
            wo.setStartedAt(now);
        }

        if ("KIT_ASSEMBLY".equals(wo.getWorkOrderType())) {
            // 1. Consume all reserved child components
            for (WorkOrderComponentAllocation alloc : wo.getComponentAllocations()) {
                if (!"ALLOCATED".equals(alloc.getAllocationStatus())) {
                    continue;
                }
                inventoryService.consumeReservedKittingStock(
                        wo.getWorkOrderNumber(),
                        alloc.getSourceLocationCode(),
                        alloc.getSourceLpn(),
                        alloc.getComponentSkuCode(),
                        alloc.getLotNumber(),
                        alloc.getAllocatedQty(),
                        "KIT_COMPONENT_CONSUMED",
                        wo.getAssemblyStationCode(),
                        req.getOperatorId()
                );
                alloc.setConsumedQty(alloc.getAllocatedQty());
                alloc.setAllocationStatus("CONSUMED");
            }

            // 2. Book finished assembled kits into targetOutputLocationCode
            inventoryService.produceKittingOutputStock(
                    wo.getWorkOrderNumber(),
                    wo.getTargetOutputLocationCode(),
                    wo.getOutputKitLpn(),
                    wo.getKitSkuCode(),
                    wo.getKitUom(),
                    wo.getOutputKitLotNumber(),
                    wo.getOutputKitExpiryDate(),
                    goodKits,
                    scrapKits,
                    "KIT_FINISHED_PRODUCED",
                    wo.getAssemblyStationCode(),
                    req.getOperatorId()
            );

            // 3. Optionally trigger Directed Putaway (Module 09) to move finished kits from staging to pick/reserve rack
            if (wo.isTriggerPutawayTask() && goodKits > 0.0) {
                outboxPublisher.recordEvent(
                        tenantId,
                        "KittingWorkOrder",
                        wo.getId() + ":PUTAWAY",
                        "PUTAWAY_ELIGIBLE",
                        INBOUND_EVENTS_TOPIC,
                        Map.ofEntries(
                                Map.entry("tenantId", tenantId),
                                Map.entry("warehouseId", warehouseId),
                                Map.entry("sourceDocument", wo.getWorkOrderNumber()),
                                Map.entry("lpn", wo.getOutputKitLpn()),
                                Map.entry("skuCode", wo.getKitSkuCode()),
                                Map.entry("uom", wo.getKitUom()),
                                Map.entry("goodQty", goodKits),
                                Map.entry("lotNumber", wo.getOutputKitLotNumber()),
                                Map.entry("stagingLocationCode", wo.getTargetOutputLocationCode()),
                                Map.entry("dispositionStatus", "READY_FOR_PUTAWAY")
                        )
                );
            }

        } else {
            // DEKIT_DISASSEMBLY:
            // 1. Consume the reserved parent kit LPN
            inventoryService.consumeReservedKittingStock(
                    wo.getWorkOrderNumber(),
                    wo.getSourceKitLocationCode(),
                    wo.getSourceKitLpn(),
                    wo.getKitSkuCode(),
                    wo.getSourceKitLotNumber(),
                    wo.getPlannedKitQuantity(),
                    "DEKIT_PARENT_CONSUMED",
                    wo.getAssemblyStationCode(),
                    req.getOperatorId()
            );

            Map<Integer, DeKitComponentRecoveryInput> recoveryMap = (req.getDeKitRecoveries() != null)
                    ? req.getDeKitRecoveries().stream()
                    .collect(Collectors.toMap(DeKitComponentRecoveryInput::getLineNumber, r -> r))
                    : Map.of();

            // 2. Book each recovered component SKU back into sellable or damaged-hold stock
            for (WorkOrderComponentAllocation alloc : wo.getComponentAllocations()) {
                DeKitComponentRecoveryInput override = recoveryMap.get(alloc.getLineNumber());
                double goodRec = (override != null && override.getRecoveredGoodQty() != null)
                        ? override.getRecoveredGoodQty()
                        : alloc.getAllocatedQty();
                double dmgRec = (override != null && override.getRecoveredDamagedQty() != null)
                        ? override.getRecoveredDamagedQty()
                        : 0.0;

                inventoryService.produceKittingOutputStock(
                        wo.getWorkOrderNumber(),
                        wo.getTargetOutputLocationCode(),
                        alloc.getSourceLpn(),
                        alloc.getComponentSkuCode(),
                        alloc.getUom(),
                        alloc.getLotNumber(),
                        alloc.getExpiryDate(),
                        goodRec,
                        dmgRec,
                        "DEKIT_COMPONENT_RETURNED",
                        wo.getAssemblyStationCode(),
                        req.getOperatorId()
                );

                alloc.setRecoveredGoodQty(goodRec);
                alloc.setRecoveredDamagedQty(dmgRec);
                alloc.setAllocationStatus("RECOVERED");
            }
        }

        wo.setCompletedKitQuantity(goodKits);
        wo.setScrapKitQuantity(scrapKits);
        wo.setCompletedByOperatorId(req.getOperatorId());
        wo.setCompletedAt(now);
        wo.setStatus("COMPLETED");

        KittingWorkOrder saved = workOrderRepository.save(wo);

        outboxPublisher.recordEvent(
                tenantId,
                "KittingWorkOrder",
                saved.getId(),
                "KIT_ASSEMBLY".equals(saved.getWorkOrderType())
                        ? "KITTING_WORK_ORDER_COMPLETED"
                        : "DEKITTING_WORK_ORDER_COMPLETED",
                INVENTORY_MOVEMENTS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("workOrderNumber", saved.getWorkOrderNumber()),
                        Map.entry("workOrderType", saved.getWorkOrderType()),
                        Map.entry("kitSkuCode", saved.getKitSkuCode()),
                        Map.entry("completedKitQuantity", saved.getCompletedKitQuantity()),
                        Map.entry("outputKitLpn", saved.getOutputKitLpn()),
                        Map.entry("targetOutputLocationCode", saved.getTargetOutputLocationCode()),
                        Map.entry("completedBy", req.getOperatorId())
                )
        );
        return saved;
    }

    @Transactional
    public KittingWorkOrder cancelWorkOrder(String workOrderNumber, String reason) {
        KittingWorkOrder wo = getWorkOrderByNumber(workOrderNumber);
        if ("COMPLETED".equals(wo.getStatus())) {
            throw new IllegalStateException("Cannot cancel an already COMPLETED work order");
        }
        if ("CANCELLED".equals(wo.getStatus())) {
            return wo;
        }

        if ("KIT_ASSEMBLY".equals(wo.getWorkOrderType())) {
            for (WorkOrderComponentAllocation alloc : wo.getComponentAllocations()) {
                if ("ALLOCATED".equals(alloc.getAllocationStatus())) {
                    inventoryService.releaseKittingReservation(
                            wo.getWorkOrderNumber(),
                            alloc.getSourceLocationCode(),
                            alloc.getSourceLpn(),
                            alloc.getComponentSkuCode(),
                            alloc.getLotNumber(),
                            alloc.getAllocatedQty(),
                            "KITTING_CANCELLED"
                    );
                    alloc.setAllocationStatus("RELEASED");
                }
            }
        } else if (wo.getSourceKitLocationCode() != null && wo.getSourceKitLpn() != null) {
            inventoryService.releaseKittingReservation(
                    wo.getWorkOrderNumber(),
                    wo.getSourceKitLocationCode(),
                    wo.getSourceKitLpn(),
                    wo.getKitSkuCode(),
                    wo.getSourceKitLotNumber(),
                    wo.getPlannedKitQuantity(),
                    "DEKITTING_CANCELLED"
            );
        }

        wo.setStatus("CANCELLED");
        wo.setCancelReason(reason != null && !reason.isBlank() ? reason : "Work order cancelled");
        return workOrderRepository.save(wo);
    }

    public KittingWorkOrder getWorkOrderByNumber(String workOrderNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return workOrderRepository.findByTenantIdAndWarehouseIdAndWorkOrderNumber(
                        tenantId, warehouseId, workOrderNumber.trim().toUpperCase())
                .orElseThrow(() -> new IllegalArgumentException("Kitting work order not found: " + workOrderNumber));
    }

    public List<KittingWorkOrder> listWorkOrders(String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return workOrderRepository.findByTenantIdAndWarehouseIdAndStatus(
                    tenantId, warehouseId, status.trim().toUpperCase());
        }
        return workOrderRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    // --- Helpers ---

    private KitBillOfMaterials resolveActiveBom(
            String tenantId, String warehouseId, String bomCode, String kitSkuCode) {

        if (bomCode != null && !bomCode.isBlank()) {
            return bomRepository.findByTenantIdAndWarehouseIdAndBomCode(
                            tenantId, warehouseId, bomCode.trim().toUpperCase())
                    .orElseThrow(() -> new IllegalArgumentException("BOM recipe not found: " + bomCode));
        }
        if (kitSkuCode != null && !kitSkuCode.isBlank()) {
            return bomRepository.findFirstByTenantIdAndWarehouseIdAndKitSkuCodeAndStatus(
                            tenantId, warehouseId, kitSkuCode.trim(), "ACTIVE")
                    .orElseThrow(() -> new IllegalArgumentException("Active BOM recipe not found for kit SKU: " + kitSkuCode));
        }
        throw new IllegalArgumentException("Either bomCode or kitSkuCode must be provided");
    }

    private double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }
}