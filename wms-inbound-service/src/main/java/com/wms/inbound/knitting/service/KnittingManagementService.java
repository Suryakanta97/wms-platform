package com.wms.inbound.knitting.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.inbound.knitting.dto.CompleteKnittingOrderRequest;
import com.wms.inbound.knitting.dto.ProduceRollsRequest;
import com.wms.inbound.knitting.dto.RollProductionItem;
import com.wms.inbound.knitting.dto.YarnIssueRequest;
import com.wms.inbound.knitting.model.FabricRoll;
import com.wms.inbound.knitting.model.KnittingOrder;
import com.wms.inbound.knitting.model.YarnIssueRecord;
import com.wms.inbound.knitting.model.YarnRequirementLine;
import com.wms.inbound.knitting.repository.KnittingOrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class KnittingManagementService {

    private static final String INBOUND_TOPIC = "wms.inbound.events";

    private final KnittingOrderRepository knittingOrderRepository;
    private final OutboxPublisher outboxPublisher;

    @Transactional
    public KnittingOrder createKnittingOrder(KnittingOrder order) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(order.getWarehouseId());

        knittingOrderRepository.findByTenantIdAndWarehouseIdAndKnittingOrderNumber(
                        tenantId, warehouseId, order.getKnittingOrderNumber())
                .ifPresent(existing -> {
                    throw new IllegalArgumentException(
                            "Knitting order already exists: " + order.getKnittingOrderNumber());
                });

        order.setTenantId(tenantId);
        order.setWarehouseId(warehouseId);
        order.setExecutionType(order.getExecutionType().toUpperCase());
        order.setProducedFabricQtyKg(0.0);
        order.setTotalRollsProduced(0);
        order.setActualWastageKg(0.0);
        order.setStatus("CREATED");

        if (order.getAllowedWastagePct() == null) {
            order.setAllowedWastagePct(3.0);
        }
        if (order.getYarnIssues() == null) {
            order.setYarnIssues(new ArrayList<>());
        }
        if (order.getGeneratedRolls() == null) {
            order.setGeneratedRolls(new ArrayList<>());
        }

        for (YarnRequirementLine reqLine : order.getYarnRequirements()) {
            reqLine.setIssuedQtyKg(0.0);
            reqLine.setConsumedQtyKg(0.0);
        }

        KnittingOrder saved = knittingOrderRepository.save(order);

        outboxPublisher.recordEvent(
                tenantId,
                "KnittingOrder",
                saved.getId(),
                "KNITTING_ORDER_CREATED",
                INBOUND_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("knittingOrderNumber", saved.getKnittingOrderNumber()),
                        Map.entry("executionType", saved.getExecutionType()),
                        Map.entry("fabricSkuCode", saved.getFabricSkuCode()),
                        Map.entry("plannedFabricQtyKg", saved.getPlannedFabricQtyKg())
                )
        );
        return saved;
    }

    /**
     * Issues raw yarn LPNs from warehouse storage to the knitting floor or subcontractor.
     * Emits YARN_ISSUED so wms-inventory-service deducts raw yarn stock from sourceLocationCode.
     */
    @Transactional
    public KnittingOrder issueYarn(String knittingOrderNumber, YarnIssueRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(null);

        KnittingOrder order = getByOrderNumber(knittingOrderNumber);
        if ("COMPLETED".equals(order.getStatus()) || "CANCELLED".equals(order.getStatus())) {
            throw new IllegalStateException("Cannot issue yarn to order in status: " + order.getStatus());
        }

        YarnRequirementLine bomLine = order.getYarnRequirements().stream()
                .filter(l -> req.getYarnSkuCode().equalsIgnoreCase(l.getYarnSkuCode()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Yarn SKU " + req.getYarnSkuCode() + " is not in BOM for order " + knittingOrderNumber));

        if (bomLine.getRequiredYarnLot() != null && !bomLine.getRequiredYarnLot().isBlank()
                && req.getLotNumber() != null && !bomLine.getRequiredYarnLot().equalsIgnoreCase(req.getLotNumber())) {
            throw new IllegalStateException(String.format(
                    "Yarn lot mismatch: order requires lot %s but scanned lot %s",
                    bomLine.getRequiredYarnLot(), req.getLotNumber()
            ));
        }

        double updatedIssued = (bomLine.getIssuedQtyKg() != null ? bomLine.getIssuedQtyKg() : 0.0) + req.getIssueQtyKg();
        bomLine.setIssuedQtyKg(updatedIssued);

        String targetDestination = "JOB_WORK_SUBCONTRACTOR".equals(order.getExecutionType())
                ? String.valueOf(order.getSubcontractorCode())
                : String.valueOf(order.getMachineCode());

        String issueNo = "YISS-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        YarnIssueRecord issueRecord = YarnIssueRecord.builder()
                .issueNumber(issueNo)
                .yarnSkuCode(req.getYarnSkuCode())
                .sourceLpn(req.getSourceLpn())
                .sourceLocationCode(req.getSourceLocationCode())
                .targetMachineOrVendorCode(targetDestination)
                .lotNumber(req.getLotNumber())
                .issuedQtyKg(req.getIssueQtyKg())
                .issuedByOperatorId(req.getOperatorId())
                .issuedAt(Instant.now())
                .build();

        order.getYarnIssues().add(issueRecord);
        if ("CREATED".equals(order.getStatus())) {
            order.setStatus("YARN_ISSUED");
        }

        KnittingOrder saved = knittingOrderRepository.save(order);

        outboxPublisher.recordEvent(
                tenantId,
                "KnittingOrder",
                saved.getId(),
                "YARN_ISSUED",
                INBOUND_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("knittingOrderNumber", saved.getKnittingOrderNumber()),
                        Map.entry("issueNumber", issueNo),
                        Map.entry("yarnSkuCode", req.getYarnSkuCode()),
                        Map.entry("sourceLpn", req.getSourceLpn()),
                        Map.entry("sourceLocationCode", req.getSourceLocationCode()),
                        Map.entry("lotNumber", String.valueOf(req.getLotNumber())),
                        Map.entry("issuedQtyKg", req.getIssueQtyKg()),
                        Map.entry("targetDestination", targetDestination)
                )
        );
        return saved;
    }

    /**
     * Records knitted fabric output and generates serialized Greige Fabric Roll LPNs.
     * Routes each roll to Module 07 (QC_HOLD) or Module 09 (READY_FOR_PUTAWAY).
     */
    @Transactional
    public KnittingOrder recordRollProduction(String knittingOrderNumber, ProduceRollsRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(null);

        KnittingOrder order = getByOrderNumber(knittingOrderNumber);
        if ("CREATED".equals(order.getStatus())) {
            throw new IllegalStateException("Issue yarn to the knitting order before recording roll production");
        }
        if ("COMPLETED".equals(order.getStatus()) || "CANCELLED".equals(order.getStatus())) {
            throw new IllegalStateException("Cannot record production for order in status: " + order.getStatus());
        }

        double totalIssuedYarnKg = order.getYarnRequirements().stream()
                .mapToDouble(l -> l.getIssuedQtyKg() != null ? l.getIssuedQtyKg() : 0.0)
                .sum();
        double batchProducedKg = req.getRolls().stream()
                .mapToDouble(RollProductionItem::getNetWeightKg)
                .sum();
        double cumulativeProducedKg = (order.getProducedFabricQtyKg() != null ? order.getProducedFabricQtyKg() : 0.0)
                + batchProducedKg;

        if (cumulativeProducedKg > totalIssuedYarnKg * 1.02) {
            throw new IllegalStateException(String.format(
                    "Produced fabric weight (%.2f kg) cannot exceed total issued yarn weight (%.2f kg)",
                    cumulativeProducedKg, totalIssuedYarnKg
            ));
        }

        List<String> consumedYarnLots = order.getYarnIssues().stream()
                .map(YarnIssueRecord::getLotNumber)
                .filter(lot -> lot != null && !lot.isBlank())
                .distinct()
                .toList();

        String activeMachine = (req.getMachineCode() != null && !req.getMachineCode().isBlank())
                ? req.getMachineCode()
                : order.getMachineCode();
        String fabricLot = (req.getFabricLotNumber() != null && !req.getFabricLotNumber().isBlank())
                ? req.getFabricLotNumber()
                : "FLOT-" + order.getKnittingOrderNumber();
        String stagingLoc = (req.getStagingLocationCode() != null && !req.getStagingLocationCode().isBlank())
                ? req.getStagingLocationCode()
                : "KNIT-OUT-STAGE-01";

        List<FabricRoll> newlyGeneratedRolls = new ArrayList<>();
        int rollSeq = order.getGeneratedRolls().size();

        for (RollProductionItem item : req.getRolls()) {
            rollSeq++;
            String rollNo = (item.getRollNumber() != null && !item.getRollNumber().isBlank())
                    ? item.getRollNumber()
                    : String.format("%s-R%03d", order.getKnittingOrderNumber(), rollSeq);
            String rollLpn = (item.getRollLpn() != null && !item.getRollLpn().isBlank())
                    ? item.getRollLpn()
                    : "LPN-ROLL-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

            String disposition = req.isQcRequired() ? "QC_HOLD" : "READY_FOR_PUTAWAY";

            FabricRoll roll = FabricRoll.builder()
                    .rollNumber(rollNo)
                    .rollLpn(rollLpn)
                    .fabricSkuCode(order.getFabricSkuCode())
                    .machineCode(activeMachine)
                    .shiftCode(req.getShiftCode())
                    .knitterOperatorId(req.getOperatorId())
                    .netWeightKg(item.getNetWeightKg())
                    .grossWeightKg(item.getGrossWeightKg() != null ? item.getGrossWeightKg() : item.getNetWeightKg() + 0.8)
                    .lengthMeters(item.getLengthMeters())
                    .actualGsm(item.getActualGsm() != null ? item.getActualGsm() : order.getTargetGsm())
                    .widthInches(item.getWidthInches() != null ? item.getWidthInches() : order.getTargetWidthInches())
                    .fabricLotNumber(fabricLot)
                    .consumedYarnLots(consumedYarnLots)
                    .stagingLocationCode(stagingLoc)
                    .qcRequired(req.isQcRequired())
                    .dispositionStatus(disposition)
                    .producedAt(Instant.now())
                    .customAttributes(item.getCustomAttributes())
                    .build();

            order.getGeneratedRolls().add(roll);
            newlyGeneratedRolls.add(roll);
        }

        if (order.getStartedAt() == null) {
            order.setStartedAt(Instant.now());
        }
        order.setProducedFabricQtyKg(cumulativeProducedKg);
        order.setTotalRollsProduced(order.getGeneratedRolls().size());
        order.setStatus("IN_PRODUCTION");

        KnittingOrder saved = knittingOrderRepository.save(order);

        // Emit per-roll events for Inventory (Module 10), Quality Control (Module 07), and Directed Putaway (Module 09)
        for (FabricRoll roll : newlyGeneratedRolls) {
            outboxPublisher.recordEvent(
                    tenantId,
                    "FabricRoll",
                    roll.getRollLpn(),
                    "KNITTING_ROLL_PRODUCED",
                    INBOUND_TOPIC,
                    Map.ofEntries(
                            Map.entry("tenantId", tenantId),
                            Map.entry("warehouseId", warehouseId),
                            Map.entry("knittingOrderNumber", saved.getKnittingOrderNumber()),
                            Map.entry("rollNumber", roll.getRollNumber()),
                            Map.entry("lpn", roll.getRollLpn()),
                            Map.entry("skuCode", roll.getFabricSkuCode()),
                            Map.entry("uom", "KG"),
                            Map.entry("goodQty", roll.getNetWeightKg()),
                            Map.entry("lotNumber", roll.getFabricLotNumber()),
                            Map.entry("stagingLocationCode", roll.getStagingLocationCode()),
                            Map.entry("dispositionStatus", roll.getDispositionStatus())
                    )
            );

            String routingEventType = roll.isQcRequired() ? "RECEIPT_QC_REQUIRED" : "PUTAWAY_ELIGIBLE";
            outboxPublisher.recordEvent(
                    tenantId,
                    "FabricRoll",
                    roll.getRollLpn() + ":ROUTE",
                    routingEventType,
                    INBOUND_TOPIC,
                    Map.ofEntries(
                            Map.entry("tenantId", tenantId),
                            Map.entry("warehouseId", warehouseId),
                            Map.entry("sourceDocument", saved.getKnittingOrderNumber()),
                            Map.entry("lpn", roll.getRollLpn()),
                            Map.entry("skuCode", roll.getFabricSkuCode()),
                            Map.entry("uom", "KG"),
                            Map.entry("goodQty", roll.getNetWeightKg()),
                            Map.entry("lotNumber", roll.getFabricLotNumber()),
                            Map.entry("stagingLocationCode", roll.getStagingLocationCode()),
                            Map.entry("dispositionStatus", roll.getDispositionStatus())
                    )
            );
        }

        return saved;
    }

    /**
     * Reconciles total issued yarn vs. produced greige fabric weight + process wastage and closes the order.
     */
    @Transactional
    public KnittingOrder completeKnittingOrder(String knittingOrderNumber, CompleteKnittingOrderRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(null);

        KnittingOrder order = getByOrderNumber(knittingOrderNumber);
        if (!"IN_PRODUCTION".equals(order.getStatus())) {
            throw new IllegalStateException("Only IN_PRODUCTION knitting orders can be completed. Current: " + order.getStatus());
        }

        double totalIssued = order.getYarnRequirements().stream()
                .mapToDouble(l -> l.getIssuedQtyKg() != null ? l.getIssuedQtyKg() : 0.0)
                .sum();
        double produced = order.getProducedFabricQtyKg() != null ? order.getProducedFabricQtyKg() : 0.0;
        double wastage = req.getRecordedWastageKg() != null
                ? req.getRecordedWastageKg()
                : Math.max(0.0, totalIssued - produced);

        // Allocate consumed yarn proportionally across BOM lines
        if (totalIssued > 0.0) {
            for (YarnRequirementLine line : order.getYarnRequirements()) {
                double lineIssued = line.getIssuedQtyKg() != null ? line.getIssuedQtyKg() : 0.0;
                double ratio = lineIssued / totalIssued;
                line.setConsumedQtyKg(Math.round((produced + wastage) * ratio * 100.0) / 100.0);
            }
        }

        order.setActualWastageKg(wastage);
        order.setCompletedAt(Instant.now());
        order.setStatus("COMPLETED");

        KnittingOrder saved = knittingOrderRepository.save(order);

        outboxPublisher.recordEvent(
                tenantId,
                "KnittingOrder",
                saved.getId(),
                "KNITTING_ORDER_COMPLETED",
                INBOUND_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("knittingOrderNumber", saved.getKnittingOrderNumber()),
                        Map.entry("fabricSkuCode", saved.getFabricSkuCode()),
                        Map.entry("producedFabricQtyKg", produced),
                        Map.entry("actualWastageKg", wastage),
                        Map.entry("totalRollsProduced", saved.getTotalRollsProduced()),
                        Map.entry("completedBy", req.getCompletedByOperatorId())
                )
        );
        return saved;
    }

    public KnittingOrder getByOrderNumber(String knittingOrderNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(null);
        return knittingOrderRepository
                .findByTenantIdAndWarehouseIdAndKnittingOrderNumber(tenantId, warehouseId, knittingOrderNumber)
                .orElseThrow(() -> new IllegalArgumentException("Knitting order not found: " + knittingOrderNumber));
    }

    public List<KnittingOrder> listKnittingOrders(String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(null);
        if (status != null && !status.isBlank()) {
            return knittingOrderRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        return knittingOrderRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    private String requireWarehouseId(String payloadWh) {
        String wh = (payloadWh != null && !payloadWh.isBlank()) ? payloadWh : TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header or warehouseId field is required");
        }
        return wh;
    }
}