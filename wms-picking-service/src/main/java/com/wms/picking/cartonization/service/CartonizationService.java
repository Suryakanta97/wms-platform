package com.wms.picking.cartonization.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.picking.cartonization.client.CatalogDimensionClient;
import com.wms.picking.cartonization.client.CatalogDimensionClient.ItemPackSpec;
import com.wms.picking.cartonization.dto.CartonItemInput;
import com.wms.picking.cartonization.dto.OptimizeCartonizationRequest;
import com.wms.picking.cartonization.model.CartonItemAssignment;
import com.wms.picking.cartonization.model.CartonType;
import com.wms.picking.cartonization.model.CartonizationPlan;
import com.wms.picking.cartonization.model.PlannedCarton;
import com.wms.picking.cartonization.repository.CartonTypeRepository;
import com.wms.picking.cartonization.repository.CartonizationPlanRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CartonizationService {

    private static final String OUTBOUND_PICKING_TOPIC = "wms.outbound.picking";

    private final CartonTypeRepository cartonTypeRepository;
    private final CartonizationPlanRepository planRepository;
    private final CatalogDimensionClient catalogDimensionClient;
    private final OutboxPublisher outboxPublisher;

    // --- Customer Carton Catalog Management ---

    @Transactional
    public CartonType registerCartonType(CartonType cartonType) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        cartonTypeRepository.findByTenantIdAndWarehouseIdAndCartonCode(
                        tenantId, warehouseId, cartonType.getCartonCode())
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Carton type already exists: " + cartonType.getCartonCode());
                });

        cartonType.setTenantId(tenantId);
        cartonType.setWarehouseId(warehouseId);
        cartonType.setContainerCategory(cartonType.getContainerCategory().trim().toUpperCase());
        if (cartonType.getMaxFillPercent() == null || cartonType.getMaxFillPercent() <= 0.0) {
            cartonType.setMaxFillPercent(85.0);
        }
        return cartonTypeRepository.save(cartonType);
    }

    public List<CartonType> listCartonTypes(boolean activeOnly) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return activeOnly
                ? cartonTypeRepository.findByTenantIdAndWarehouseIdAndActiveTrue(tenantId, warehouseId)
                : cartonTypeRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    // --- Packing Optimization & Carton Assignment ---

    @Transactional
    public CartonizationPlan optimizeOrderCartons(OptimizeCartonizationRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        // Mark any prior PLANNED plan for the same order as SUPERSEDED
        planRepository.findFirstByTenantIdAndWarehouseIdAndOrderNumberAndStatusInOrderByCreatedAtDesc(
                        tenantId, warehouseId, req.getOrderNumber(), List.of("PLANNED"))
                .ifPresent(prev -> {
                    prev.setStatus("SUPERSEDED");
                    planRepository.save(prev);
                });

        List<CartonType> availableCartons = loadEligibleCartonCatalog(
                tenantId, warehouseId, req.getOwnerCustomerCode(), req.getAllowedCartonCodes());

        List<PlannedCarton> plannedCartons = new ArrayList<>();
        List<UnitToPack> boxableUnits = new ArrayList<>();
        double totalPackagingCost = 0.0;
        int cartonSeq = 1;

        // Step 1: Resolve 3D specs from Catalog and separate Ship-In-Own-Container (SIOC / Roll / Pallet) items
        for (CartonItemInput input : req.getItems()) {
            ItemPackSpec spec = catalogDimensionClient.resolveItemSpec(
                    tenantId, warehouseId, input.getSkuCode(), input.getUom(),
                    input.getLengthCm(), input.getWidthCm(), input.getHeightCm(),
                    input.getWeightKg(), input.getShipInOwnContainer()
            );

            String desc = (input.getSkuDescription() != null && !input.getSkuDescription().isBlank())
                    ? input.getSkuDescription()
                    : spec.getDescription();
            String lot = (input.getLotNumber() != null && !input.getLotNumber().isBlank())
                    ? input.getLotNumber()
                    : "NONE";

            if (spec.isShipInOwnContainer()) {
                // Each discrete roll/pallet/SIOC case gets its own pre-assigned shipping LPN
                int count = (int) Math.max(1, Math.ceil(input.getQuantity()));
                double qtyPerUnit = input.getQuantity() / count;

                for (int i = 0; i < count; i++) {
                    double unitWt = spec.getWeightKg() * qtyPerUnit;
                    double unitVol = spec.getVolumeCcm() * qtyPerUnit;

                    CartonItemAssignment itemAssign = CartonItemAssignment.builder()
                            .orderLineNumber(input.getOrderLineNumber())
                            .skuCode(input.getSkuCode())
                            .skuDescription(desc)
                            .uom(input.getUom())
                            .lotNumber(lot)
                            .quantity(Math.round(qtyPerUnit * 1000.0) / 1000.0)
                            .unitWeightKg(spec.getWeightKg())
                            .unitVolumeCcm(spec.getVolumeCcm())
                            .totalWeightKg(Math.round(unitWt * 1000.0) / 1000.0)
                            .totalVolumeCcm(Math.round(unitVol * 1000.0) / 1000.0)
                            .build();

                    plannedCartons.add(PlannedCarton.builder()
                            .cartonSequence(cartonSeq++)
                            .preAssignedCartonLpn("CTN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                            .cartonCode("ROLL".equalsIgnoreCase(input.getUom()) ? "ROLL_WRAP_SIOC" : "SIOC_ORIGINAL")
                            .containerCategory("ROLL".equalsIgnoreCase(input.getUom()) ? "ROLL_WRAP" : "SIOC")
                            .shipInOwnContainer(true)
                            .innerLengthCm(spec.getLengthCm())
                            .innerWidthCm(spec.getWidthCm())
                            .innerHeightCm(spec.getHeightCm())
                            .tareWeightKg(0.5)
                            .netItemsWeightKg(Math.round(unitWt * 1000.0) / 1000.0)
                            .estimatedGrossWeightKg(Math.round((unitWt + 0.5) * 1000.0) / 1000.0)
                            .usedVolumeCcm(Math.round(unitVol * 1000.0) / 1000.0)
                            .usableVolumeCcm(Math.round(unitVol * 1000.0) / 1000.0)
                            .volumeUtilizationPct(100.0)
                            .weightUtilizationPct(100.0)
                            .items(new ArrayList<>(List.of(itemAssign)))
                            .build());
                }
            } else {
                // Expand into individual packable units for First-Fit Decreasing (FFD) bin packing
                int wholeUnits = (int) Math.floor(input.getQuantity());
                double fractionalRemainder = input.getQuantity() - wholeUnits;

                for (int i = 0; i < wholeUnits; i++) {
                    boxableUnits.add(new UnitToPack(
                            input.getOrderLineNumber(), input.getSkuCode(), desc, input.getUom(),
                            lot, 1.0, spec.getLengthCm(), spec.getWidthCm(), spec.getHeightCm(),
                            spec.getWeightKg(), spec.getVolumeCcm()
                    ));
                }
                if (fractionalRemainder > 0.001) {
                    boxableUnits.add(new UnitToPack(
                            input.getOrderLineNumber(), input.getSkuCode(), desc, input.getUom(),
                            lot, Math.round(fractionalRemainder * 1000.0) / 1000.0,
                            spec.getLengthCm(), spec.getWidthCm(), spec.getHeightCm(),
                            spec.getWeightKg() * fractionalRemainder,
                            spec.getVolumeCcm() * fractionalRemainder
                    ));
                }
            }
        }

        // Step 2: Pack boxable units using First-Fit Decreasing (largest volume, then heaviest weight first)
        if (!boxableUnits.isEmpty()) {
            if (availableCartons.isEmpty()) {
                throw new IllegalStateException(
                        "No active CartonType containers configured for tenant=" + tenantId + " warehouse=" + warehouseId);
            }

            boxableUnits.sort(Comparator
                    .comparingDouble(UnitToPack::volumeCcm).reversed()
                    .thenComparing(Comparator.comparingDouble(UnitToPack::weightKg).reversed()));

            double totalRemainingVolume = boxableUnits.stream().mapToDouble(UnitToPack::volumeCcm).sum();
            double totalRemainingWeight = boxableUnits.stream().mapToDouble(UnitToPack::weightKg).sum();

            List<OpenBoxState> openBoxes = new ArrayList<>();

            for (UnitToPack unit : boxableUnits) {
                OpenBoxState targetBox = null;

                // Try placing into an already-open carton (First-Fit)
                for (OpenBoxState box : openBoxes) {
                    if (box.canFit(unit)) {
                        targetBox = box;
                        break;
                    }
                }

                // If no open box can accommodate this unit, select the smallest/cheapest eligible CartonType
                if (targetBox == null) {
                    CartonType chosenType = selectBestCartonForRemaining(
                            availableCartons, unit, totalRemainingVolume, totalRemainingWeight, req.isPreferSingleCarton());
                    targetBox = new OpenBoxState(chosenType);
                    openBoxes.add(targetBox);
                    totalPackagingCost += (chosenType.getUnitCost() != null ? chosenType.getUnitCost() : 0.0);
                }

                targetBox.addUnit(unit);
                totalRemainingVolume = Math.max(0.0, totalRemainingVolume - unit.volumeCcm());
                totalRemainingWeight = Math.max(0.0, totalRemainingWeight - unit.weightKg());
            }

            for (OpenBoxState box : openBoxes) {
                plannedCartons.add(box.toPlannedCarton(cartonSeq++));
            }
        }

        double totalItemsQty = req.getItems().stream().mapToDouble(CartonItemInput::getQuantity).sum();
        double totalGrossWeight = plannedCartons.stream().mapToDouble(PlannedCarton::getEstimatedGrossWeightKg).sum();
        double avgVolUtil = plannedCartons.isEmpty()
                ? 0.0
                : plannedCartons.stream().mapToDouble(PlannedCarton::getVolumeUtilizationPct).average().orElse(0.0);

        CartonizationPlan plan = new CartonizationPlan();
        plan.setTenantId(tenantId);
        plan.setWarehouseId(warehouseId);
        plan.setPlanNumber("CTNP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        plan.setOrderNumber(req.getOrderNumber());
        plan.setWaveNumber(req.getWaveNumber());
        plan.setSortSessionNumber(req.getSortSessionNumber());
        plan.setCustomerCode(req.getCustomerCode());
        plan.setOwnerCustomerCode(req.getOwnerCustomerCode());
        plan.setOptimizationAlgorithm(req.isPreferSingleCarton() ? "SINGLE_CARTON_FIRST_FFD" : "FFD_3D_VOLUME_WEIGHT");
        plan.setTotalCartonsPlanned(plannedCartons.size());
        plan.setTotalItemsQuantity(Math.round(totalItemsQty * 1000.0) / 1000.0);
        plan.setTotalEstimatedGrossWeightKg(Math.round(totalGrossWeight * 1000.0) / 1000.0);
        plan.setAverageVolumeUtilizationPct(Math.round(avgVolUtil * 100.0) / 100.0);
        plan.setTotalEstimatedPackagingCost(Math.round(totalPackagingCost * 100.0) / 100.0);
        plan.setPlannedCartons(plannedCartons);
        plan.setPlannedByOperatorId(req.getOperatorId());
        plan.setPlannedAt(Instant.now());
        plan.setStatus("PLANNED");
        plan.setCustomAttributes(req.getCustomAttributes());

        CartonizationPlan saved = planRepository.save(plan);

        outboxPublisher.recordEvent(
                tenantId,
                "CartonizationPlan",
                saved.getId(),
                "CARTONIZATION_PLANNED",
                OUTBOUND_PICKING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("planNumber", saved.getPlanNumber()),
                        Map.entry("orderNumber", saved.getOrderNumber()),
                        Map.entry("waveNumber", String.valueOf(saved.getWaveNumber())),
                        Map.entry("totalCartonsPlanned", saved.getTotalCartonsPlanned()),
                        Map.entry("totalEstimatedGrossWeightKg", saved.getTotalEstimatedGrossWeightKg()),
                        Map.entry("averageVolumeUtilizationPct", saved.getAverageVolumeUtilizationPct())
                )
        );
        return saved;
    }

    /**
     * Hook invoked by Module 18 (Packing) when a pack station loads this cartonization plan.
     */
    @Transactional
    public CartonizationPlan markPlanAppliedToPacking(String planNumber) {
        CartonizationPlan plan = getByPlanNumber(planNumber);
        plan.setStatus("APPLIED_TO_PACKING");
        return planRepository.save(plan);
    }

    public Optional<CartonizationPlan> findActivePlanForOrder(String orderNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return planRepository.findFirstByTenantIdAndWarehouseIdAndOrderNumberAndStatusInOrderByCreatedAtDesc(
                tenantId, warehouseId, orderNumber, List.of("PLANNED", "APPLIED_TO_PACKING"));
    }

    public CartonizationPlan getByPlanNumber(String planNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return planRepository.findByTenantIdAndWarehouseIdAndPlanNumber(tenantId, warehouseId, planNumber)
                .orElseThrow(() -> new IllegalArgumentException("Cartonization plan not found: " + planNumber));
    }

    public List<CartonizationPlan> listPlans(String waveNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (waveNumber != null && !waveNumber.isBlank()) {
            return planRepository.findByTenantIdAndWarehouseIdAndWaveNumber(tenantId, warehouseId, waveNumber);
        }
        return planRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    // --- Bin-Packing Helpers ---

    private List<CartonType> loadEligibleCartonCatalog(
            String tenantId, String warehouseId, String ownerCustomerCode, List<String> allowedCartonCodes) {

        return cartonTypeRepository.findByTenantIdAndWarehouseIdAndActiveTrue(tenantId, warehouseId).stream()
                .filter(c -> ownerCustomerCode == null || ownerCustomerCode.isBlank()
                        || c.getOwnerCustomerCode() == null || c.getOwnerCustomerCode().isBlank()
                        || ownerCustomerCode.equalsIgnoreCase(c.getOwnerCustomerCode()))
                .filter(c -> allowedCartonCodes == null || allowedCartonCodes.isEmpty()
                        || allowedCartonCodes.stream().anyMatch(code -> code.equalsIgnoreCase(c.getCartonCode())))
                .sorted(Comparator
                        .comparingDouble(CartonType::getUsableVolumeCcm)
                        .thenComparingDouble(c -> c.getUnitCost() != null ? c.getUnitCost() : 0.0))
                .toList();
    }

    private CartonType selectBestCartonForRemaining(
            List<CartonType> sortedCatalog,
            UnitToPack mandatoryUnit,
            double totalRemainingVolume,
            double totalRemainingWeight,
            boolean preferSingleCarton) {

        List<CartonType> capableForUnit = sortedCatalog.stream()
                .filter(c -> fitsDimensionsWithRotation(
                        mandatoryUnit.lengthCm(), mandatoryUnit.widthCm(), mandatoryUnit.heightCm(),
                        c.getInnerLengthCm(), c.getInnerWidthCm(), c.getInnerHeightCm()))
                .filter(c -> c.getUsableVolumeCcm() + 0.001 >= mandatoryUnit.volumeCcm())
                .filter(c -> c.getMaxPayloadWeightKg() + 0.001 >= mandatoryUnit.weightKg())
                .toList();

        if (capableForUnit.isEmpty()) {
            throw new IllegalStateException(String.format(
                    "No active carton type can fit SKU %s (%.1fx%.1fx%.1f cm, %.2f kg)",
                    mandatoryUnit.skuCode(),
                    mandatoryUnit.lengthCm(), mandatoryUnit.widthCm(), mandatoryUnit.heightCm(),
                    mandatoryUnit.weightKg()
            ));
        }

        if (preferSingleCarton) {
            // Pick the smallest carton capable of holding ALL remaining items in a single box if one exists
            Optional<CartonType> singleFit = capableForUnit.stream()
                    .filter(c -> c.getUsableVolumeCcm() + 0.001 >= totalRemainingVolume)
                    .filter(c -> c.getMaxPayloadWeightKg() + 0.001 >= totalRemainingWeight)
                    .findFirst();
            if (singleFit.isPresent()) {
                return singleFit.get();
            }
        }

        // Otherwise pick the largest capable carton to minimize multi-carton split count
        return capableForUnit.getLast();
    }

    private static boolean fitsDimensionsWithRotation(
            double itemL, double itemW, double itemH,
            double boxL, double boxW, double boxH) {

        double[] itemDims = new double[]{itemL, itemW, itemH};
        double[] boxDims = new double[]{boxL, boxW, boxH};
        Arrays.sort(itemDims);
        Arrays.sort(boxDims);

        return itemDims[0] <= boxDims[0] + 0.01
                && itemDims[1] <= boxDims[1] + 0.01
                && itemDims[2] <= boxDims[2] + 0.01;
    }

    private record UnitToPack(
            Integer orderLineNumber,
            String skuCode,
            String skuDescription,
            String uom,
            String lotNumber,
            double quantity,
            double lengthCm,
            double widthCm,
            double heightCm,
            double weightKg,
            double volumeCcm
    ) {}

    private static class OpenBoxState {
        private final CartonType cartonType;
        private double usedVolumeCcm = 0.0;
        private double usedWeightKg = 0.0;
        private final Map<String, CartonItemAssignment> aggregatedLines = new LinkedHashMap<>();

        OpenBoxState(CartonType cartonType) {
            this.cartonType = cartonType;
        }

        boolean canFit(UnitToPack unit) {
            boolean dimsOk = fitsDimensionsWithRotation(
                    unit.lengthCm(), unit.widthCm(), unit.heightCm(),
                    cartonType.getInnerLengthCm(), cartonType.getInnerWidthCm(), cartonType.getInnerHeightCm());
            boolean volOk = (usedVolumeCcm + unit.volumeCcm()) <= cartonType.getUsableVolumeCcm() + 0.001;
            boolean wtOk = (usedWeightKg + unit.weightKg()) <= cartonType.getMaxPayloadWeightKg() + 0.001;
            return dimsOk && volOk && wtOk;
        }

        void addUnit(UnitToPack unit) {
            usedVolumeCcm += unit.volumeCcm();
            usedWeightKg += unit.weightKg();

            String key = unit.orderLineNumber() + "|" + unit.skuCode() + "|" + unit.lotNumber();
            CartonItemAssignment existing = aggregatedLines.get(key);
            if (existing == null) {
                aggregatedLines.put(key, CartonItemAssignment.builder()
                        .orderLineNumber(unit.orderLineNumber())
                        .skuCode(unit.skuCode())
                        .skuDescription(unit.skuDescription())
                        .uom(unit.uom())
                        .lotNumber(unit.lotNumber())
                        .quantity(unit.quantity())
                        .unitWeightKg(Math.round((unit.weightKg() / unit.quantity()) * 1000.0) / 1000.0)
                        .unitVolumeCcm(Math.round((unit.volumeCcm() / unit.quantity()) * 1000.0) / 1000.0)
                        .totalWeightKg(Math.round(unit.weightKg() * 1000.0) / 1000.0)
                        .totalVolumeCcm(Math.round(unit.volumeCcm() * 1000.0) / 1000.0)
                        .build());
            } else {
                existing.setQuantity(Math.round((existing.getQuantity() + unit.quantity()) * 1000.0) / 1000.0);
                existing.setTotalWeightKg(Math.round((existing.getTotalWeightKg() + unit.weightKg()) * 1000.0) / 1000.0);
                existing.setTotalVolumeCcm(Math.round((existing.getTotalVolumeCcm() + unit.volumeCcm()) * 1000.0) / 1000.0);
            }
        }

        PlannedCarton toPlannedCarton(int sequence) {
            double tare = cartonType.getTareWeightKg() != null ? cartonType.getTareWeightKg() : 0.0;
            double usableVol = cartonType.getUsableVolumeCcm();
            double volUtil = usableVol > 0 ? Math.min(100.0, (usedVolumeCcm / usableVol) * 100.0) : 0.0;
            double wtUtil = cartonType.getMaxPayloadWeightKg() > 0
                    ? Math.min(100.0, (usedWeightKg / cartonType.getMaxPayloadWeightKg()) * 100.0)
                    : 0.0;

            return PlannedCarton.builder()
                    .cartonSequence(sequence)
                    .preAssignedCartonLpn("CTN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                    .cartonCode(cartonType.getCartonCode())
                    .containerCategory(cartonType.getContainerCategory())
                    .shipInOwnContainer(false)
                    .innerLengthCm(cartonType.getInnerLengthCm())
                    .innerWidthCm(cartonType.getInnerWidthCm())
                    .innerHeightCm(cartonType.getInnerHeightCm())
                    .tareWeightKg(tare)
                    .netItemsWeightKg(Math.round(usedWeightKg * 1000.0) / 1000.0)
                    .estimatedGrossWeightKg(Math.round((tare + usedWeightKg) * 1000.0) / 1000.0)
                    .usedVolumeCcm(Math.round(usedVolumeCcm * 1000.0) / 1000.0)
                    .usableVolumeCcm(Math.round(usableVol * 1000.0) / 1000.0)
                    .volumeUtilizationPct(Math.round(volUtil * 100.0) / 100.0)
                    .weightUtilizationPct(Math.round(wtUtil * 100.0) / 100.0)
                    .items(new ArrayList<>(aggregatedLines.values()))
                    .build();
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