package com.wms.picking.pickslip.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.picking.pickslip.client.PickSlipPrinterSpoolClient;
import com.wms.picking.pickslip.dto.GeneratePickSlipRequest;
import com.wms.picking.pickslip.dto.PickNextTaskRequest;
import com.wms.picking.pickslip.dto.PickNextTaskResponse;
import com.wms.picking.pickslip.model.PickSlipDocument;
import com.wms.picking.pickslip.model.PickSlipLine;
import com.wms.picking.pickslip.repository.PickSlipRepository;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PickNextAndSlipService {

    private static final String OUTBOUND_PICKING_TOPIC = "wms.outbound.picking";
    private static final String PICK_TASKS_COLLECTION = "pick_tasks";

    private final MongoTemplate mongoTemplate;
    private final PickSlipRepository pickSlipRepository;
    private final OutboxPublisher outboxPublisher;
    private final PickSlipPrinterSpoolClient printerSpoolClient;

    // --- Pick Next Task Engine ---

    @Transactional
    public PickNextTaskResponse assignNextPickTask(PickNextTaskRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        String pickerId = req.getPickerOperatorId().trim();

        // 1. First check if this picker already has an active IN_PROGRESS task to resume
        Query existingInProgress = new Query(Criteria.where("tenantId").is(tenantId)
                .and("warehouseId").is(warehouseId)
                .and("assignedOperatorId").is(pickerId)
                .and("status").is("IN_PROGRESS"));
        Document activeTask = mongoTemplate.findOne(existingInProgress, Document.class, PICK_TASKS_COLLECTION);

        if (activeTask != null) {
            return buildNextTaskResponse(tenantId, warehouseId, req, activeTask, 0,
                    "Resuming active IN_PROGRESS pick task assigned to " + pickerId);
        }

        // 2. Query all open/unassigned pick tasks in this warehouse
        Criteria criteria = Criteria.where("tenantId").is(tenantId)
                .and("warehouseId").is(warehouseId)
                .and("status").in("OPEN", "PENDING", "CREATED", "ASSIGNED");

        if (req.getPreferredZoneCode() != null && !req.getPreferredZoneCode().isBlank()) {
            criteria.and("zoneCode").is(req.getPreferredZoneCode().trim().toUpperCase());
        }
        if (req.getWaveNumber() != null && !req.getWaveNumber().isBlank()) {
            criteria.and("waveNumber").is(req.getWaveNumber().trim());
        }

        List<Document> candidates = mongoTemplate.find(new Query(criteria), Document.class, PICK_TASKS_COLLECTION)
                .stream()
                .filter(doc -> {
                    String assigned = str(doc.get("assignedOperatorId"));
                    return assigned.isBlank() || assigned.equalsIgnoreCase(pickerId);
                })
                .toList();

        if (candidates.isEmpty()) {
            return PickNextTaskResponse.builder()
                    .taskAvailable(false)
                    .pickerOperatorId(pickerId)
                    .message("No open pick tasks available in queue for warehouse " + warehouseId)
                    .build();
        }

        // 3. Rank by Priority (URGENT > HIGH > NORMAL) then Serpentine Aisle Proximity
        int pickerAisle = extractAisleNumber(req.getCurrentLocationCode());
        List<Document> ranked = new ArrayList<>(candidates);
        ranked.sort(Comparator
                .comparingInt((Document d) -> priorityRank(str(d.get("priority"))))
                .thenComparingInt(d -> Math.abs(extractAisleNumber(str(d.get("locationCode"))) - pickerAisle))
                .thenComparing(d -> str(d.get("locationCode"))));

        Document chosen = null;
        int walkMeters = 12;

        for (Document candidate : ranked) {
            String taskNo = str(candidate.get("pickTaskNumber"));
            if (!req.isAutoClaimTask()) {
                chosen = candidate;
                walkMeters = Math.max(5, Math.abs(extractAisleNumber(str(candidate.get("locationCode"))) - pickerAisle) * 8);
                break;
            }

            // Atomic findAndModify lock so two pickers never claim the same task concurrently
            Query lockQuery = new Query(Criteria.where("tenantId").is(tenantId)
                    .and("warehouseId").is(warehouseId)
                    .and("pickTaskNumber").is(taskNo)
                    .and("status").in("OPEN", "PENDING", "CREATED", "ASSIGNED"));

            Update claimUpdate = new Update()
                    .set("status", "IN_PROGRESS")
                    .set("assignedOperatorId", pickerId)
                    .set("startedAt", Instant.now());

            Document claimed = mongoTemplate.findAndModify(
                    lockQuery, claimUpdate, FindAndModifyOptions.options().returnNew(true),
                    Document.class, PICK_TASKS_COLLECTION);

            if (claimed != null) {
                chosen = claimed;
                walkMeters = Math.max(5, Math.abs(extractAisleNumber(str(claimed.get("locationCode"))) - pickerAisle) * 8);
                break;
            }
        }

        if (chosen == null) {
            return PickNextTaskResponse.builder()
                    .taskAvailable(false)
                    .pickerOperatorId(pickerId)
                    .message("All matching tasks were just claimed by other pickers; retry")
                    .build();
        }

        String taskNo = str(chosen.get("pickTaskNumber"));
        outboxPublisher.recordEvent(
                tenantId,
                "PickTask",
                taskNo,
                "PICK_NEXT_TASK_DISPATCHED",
                OUTBOUND_PICKING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("pickTaskNumber", taskNo),
                        Map.entry("assignedOperatorId", pickerId),
                        Map.entry("locationCode", str(chosen.get("locationCode"))),
                        Map.entry("skuCode", str(chosen.get("skuCode")))
                )
        );

        return buildNextTaskResponse(tenantId, warehouseId, req, chosen, walkMeters,
                "Next pick task assigned with item location " + str(chosen.get("locationCode")));
    }

    // --- Pick Slip Generator (Serpentine Walk Sequence + Printable Handover Sheet + Auto-Spool) ---

    @Transactional
    public PickSlipDocument generatePickSlip(GeneratePickSlipRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        Criteria criteria = Criteria.where("tenantId").is(tenantId)
                .and("warehouseId").is(warehouseId);

        if (req.getPickTaskNumbers() != null && !req.getPickTaskNumbers().isEmpty()) {
            criteria.and("pickTaskNumber").in(req.getPickTaskNumbers());
        } else {
            criteria.and("status").in("OPEN", "PENDING", "CREATED", "ASSIGNED", "IN_PROGRESS");
            if (req.getWaveNumber() != null && !req.getWaveNumber().isBlank()) {
                criteria.and("waveNumber").is(req.getWaveNumber().trim());
            }
            if (req.getOrderNumber() != null && !req.getOrderNumber().isBlank()) {
                criteria.and("orderNumber").is(req.getOrderNumber().trim());
            }
            if (req.getAssignedPickerId() != null && !req.getAssignedPickerId().isBlank()
                    && !req.isAutoAssignOpenTasksToPicker()) {
                criteria.and("assignedOperatorId").is(req.getAssignedPickerId().trim());
            }
        }

        List<Document> tasks = mongoTemplate.find(new Query(criteria), Document.class, PICK_TASKS_COLLECTION);
        if (tasks.isEmpty()) {
            throw new IllegalStateException("No matching pick tasks found to generate Pick Slip");
        }

        // Optionally bind all selected tasks to the assigned picker
        if (req.getAssignedPickerId() != null && !req.getAssignedPickerId().isBlank()
                && req.isAutoAssignOpenTasksToPicker()) {
            String picker = req.getAssignedPickerId().trim();
            for (Document t : tasks) {
                String tNo = str(t.get("pickTaskNumber"));
                mongoTemplate.updateFirst(
                        new Query(Criteria.where("tenantId").is(tenantId)
                                .and("warehouseId").is(warehouseId)
                                .and("pickTaskNumber").is(tNo)),
                        new Update().set("assignedOperatorId", picker),
                        PICK_TASKS_COLLECTION
                );
                t.put("assignedOperatorId", picker);
            }
        }

        // Sort pick tasks in Serpentine Warehouse Walk Order (Zone -> Aisle -> Rack/Bin)
        List<Document> sortedTasks = new ArrayList<>(tasks);
        sortedTasks.sort(Comparator
                .comparing((Document d) -> str(d.get("zoneCode")))
                .thenComparingInt(d -> extractAisleNumber(str(d.get("locationCode"))))
                .thenComparing(d -> {
                    int aisle = extractAisleNumber(str(d.get("locationCode")));
                    String loc = str(d.get("locationCode"));
                    // Reverse bin order on even aisles for serpentine S-shape walk path
                    return (aisle % 2 == 0) ? new StringBuilder(loc).reverse().toString() : loc;
                }));

        List<PickSlipLine> slipLines = new ArrayList<>();
        Set<String> distinctAisles = new HashSet<>();
        double totalUnits = 0.0;
        int seq = 1;

        for (Document doc : sortedTasks) {
            String locCode = str(doc.get("locationCode"));
            String aisleCode = !str(doc.get("aisleCode")).isBlank()
                    ? str(doc.get("aisleCode"))
                    : inferAisleCode(locCode);
            distinctAisles.add(aisleCode);

            double qty = resolvePickQuantity(doc);
            totalUnits += qty;

            slipLines.add(PickSlipLine.builder()
                    .walkSequence(seq++)
                    .pickTaskNumber(str(doc.get("pickTaskNumber")))
                    .orderNumber(str(doc.get("orderNumber")))
                    .zoneCode(str(doc.get("zoneCode")))
                    .aisleCode(aisleCode)
                    .locationCode(locCode)
                    .sourceLpn(str(doc.get("lpn")))
                    .lotNumber(str(doc.get("lotNumber")))
                    .expiryDate(str(doc.get("expiryDate")))
                    .skuCode(str(doc.get("skuCode")))
                    .skuDescription(str(doc.get("skuDescription")))
                    .quantityToPick(qty)
                    .uom(!str(doc.get("uom")).isBlank() ? str(doc.get("uom")) : "EACH")
                    .taskStatus(str(doc.get("status")))
                    .build());
        }

        String slipNo = "PSLP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        Instant now = Instant.now();

        PickSlipDocument slip = new PickSlipDocument();
        slip.setTenantId(tenantId);
        slip.setWarehouseId(warehouseId);
        slip.setPickSlipNumber(slipNo);
        slip.setSlipType(req.getSlipType() != null && !req.getSlipType().isBlank()
                ? req.getSlipType().trim().toUpperCase()
                : "PICKER_RUN_SHEET");
        slip.setWaveNumber(req.getWaveNumber() != null ? req.getWaveNumber() : str(sortedTasks.getFirst().get("waveNumber")));
        slip.setOrderNumber(req.getOrderNumber() != null ? req.getOrderNumber() : str(sortedTasks.getFirst().get("orderNumber")));
        slip.setAssignedPickerId(req.getAssignedPickerId());
        slip.setAssignedPickerName(req.getAssignedPickerName());
        slip.setTargetStagingOrPackStation(req.getTargetStagingOrPackStation() != null
                ? req.getTargetStagingOrPackStation()
                : "PACK-STN-01");
        slip.setTotalPickLines(slipLines.size());
        slip.setTotalUnitsToPick(Math.round(totalUnits * 1000.0) / 1000.0);
        slip.setDistinctAislesCount(distinctAisles.size());
        slip.setLines(slipLines);
        slip.setGeneratedAt(now);
        slip.setGeneratedByOperatorId(req.getGeneratedByOperatorId());
        slip.setStatus("GENERATED");
        slip.setPrintableHandoverSheet(renderPrintableSlip(slip));

        String workstation = (req.getPrintWorkstationId() != null && !req.getPrintWorkstationId().isBlank())
                ? req.getPrintWorkstationId().trim().toUpperCase()
                : "PICK-DESK-01";
        slip.setPrintWorkstationId(workstation);
        slip.setPrintSpoolStatus(req.isAutoSpoolToPrinter() ? "PENDING_SPOOL" : "SKIPPED");

        PickSlipDocument saved = pickSlipRepository.save(slip);

        boolean spooledSync = false;
        if (req.isAutoSpoolToPrinter()) {
            PickSlipPrinterSpoolClient.SpoolDispatchResult spoolRes = printerSpoolClient.spoolPickSlipToPrinter(
                    tenantId,
                    warehouseId,
                    saved,
                    workstation,
                    req.getPreferredPrinterCode(),
                    req.getPrintCopies() != null ? req.getPrintCopies() : 1,
                    req.getGeneratedByOperatorId()
            );
            spooledSync = spoolRes.spooled();
            if (spoolRes.spooled()) {
                saved.setPrintSpoolJobNumber(spoolRes.spoolJobNumber());
                saved.setAssignedPrinterCode(spoolRes.printerCode());
                saved.setPrintSpoolStatus("SPOOLED");
                saved.setPrintSpoolError(null);
            } else {
                saved.setAssignedPrinterCode(spoolRes.printerCode());
                saved.setPrintSpoolStatus("QUEUED_ASYNC_RETRY");
                saved.setPrintSpoolError(spoolRes.errorMessage());
            }
            saved = pickSlipRepository.save(saved);
        }

        outboxPublisher.recordEvent(
                tenantId,
                "PickSlipDocument",
                saved.getId(),
                "PICK_SLIP_GENERATED",
                OUTBOUND_PICKING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("pickSlipNumber", saved.getPickSlipNumber()),
                        Map.entry("slipType", saved.getSlipType()),
                        Map.entry("assignedPickerId", safeStr(saved.getAssignedPickerId(), "UNASSIGNED")),
                        Map.entry("totalPickLines", saved.getTotalPickLines()),
                        Map.entry("totalUnitsToPick", saved.getTotalUnitsToPick()),
                        Map.entry("printWorkstationId", workstation),
                        Map.entry("alreadySpooled", spooledSync),
                        Map.entry("printableHandoverSheet", saved.getPrintableHandoverSheet())
                )
        );
        return saved;
    }

    @Transactional
    public PickSlipDocument markHandedOverToPicker(String pickSlipNumber, String pickerOperatorId) {
        PickSlipDocument slip = getPickSlipByNumber(pickSlipNumber);
        if (pickerOperatorId != null && !pickerOperatorId.isBlank()) {
            slip.setAssignedPickerId(pickerOperatorId.trim());
        }
        slip.setHandedOverAt(Instant.now());
        slip.setStatus("HANDED_TO_PICKER");
        slip.setPrintableHandoverSheet(renderPrintableSlip(slip));
        return pickSlipRepository.save(slip);
    }

    public PickSlipDocument getPickSlipByNumber(String pickSlipNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return pickSlipRepository.findByTenantIdAndWarehouseIdAndPickSlipNumber(
                        tenantId, warehouseId, pickSlipNumber.trim().toUpperCase())
                .orElseThrow(() -> new IllegalArgumentException("Pick slip not found: " + pickSlipNumber));
    }

    public List<PickSlipDocument> listPickSlips(String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return pickSlipRepository.findByTenantIdAndWarehouseIdAndStatusOrderByGeneratedAtDesc(
                    tenantId, warehouseId, status.trim().toUpperCase());
        }
        return pickSlipRepository.findByTenantIdAndWarehouseIdOrderByGeneratedAtDesc(tenantId, warehouseId);
    }

    // --- Helpers & Printable Handover Sheet Formatter ---

    private PickNextTaskResponse buildNextTaskResponse(
            String tenantId,
            String warehouseId,
            PickNextTaskRequest req,
            Document taskDoc,
            int walkMeters,
            String message) {

        String taskNo = str(taskDoc.get("pickTaskNumber"));
        PickSlipDocument slip = null;

        if (req.isIncludePickSlip()) {
            GeneratePickSlipRequest slipReq = new GeneratePickSlipRequest();
            slipReq.setSlipType("PICKER_RUN_SHEET");
            slipReq.setAssignedPickerId(req.getPickerOperatorId());
            slipReq.setAssignedPickerName(req.getPickerName());
            slipReq.setPickTaskNumbers(List.of(taskNo));
            slipReq.setAutoAssignOpenTasksToPicker(false);
            slipReq.setGeneratedByOperatorId("PICK_NEXT_ENGINE");
            slip = generatePickSlip(slipReq);
        }

        return PickNextTaskResponse.builder()
                .taskAvailable(true)
                .message(message)
                .pickerOperatorId(req.getPickerOperatorId())
                .pickTaskNumber(taskNo)
                .waveNumber(str(taskDoc.get("waveNumber")))
                .orderNumber(str(taskDoc.get("orderNumber")))
                .priority(safeStr(str(taskDoc.get("priority")), "NORMAL"))
                .zoneCode(str(taskDoc.get("zoneCode")))
                .aisleCode(inferAisleCode(str(taskDoc.get("locationCode"))))
                .locationCode(str(taskDoc.get("locationCode")))
                .sourceLpn(str(taskDoc.get("lpn")))
                .lotNumber(str(taskDoc.get("lotNumber")))
                .expiryDate(str(taskDoc.get("expiryDate")))
                .skuCode(str(taskDoc.get("skuCode")))
                .skuDescription(str(taskDoc.get("skuDescription")))
                .quantityToPick(resolvePickQuantity(taskDoc))
                .uom(safeStr(str(taskDoc.get("uom")), "EACH"))
                .estimatedWalkDistanceMeters(walkMeters)
                .taskStatus(str(taskDoc.get("status")))
                .pickSlip(slip)
                .build();
    }

    private String renderPrintableSlip(PickSlipDocument slip) {
        String ts = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'")
                .withZone(ZoneOffset.UTC)
                .format(slip.getGeneratedAt() != null ? slip.getGeneratedAt() : Instant.now());

        StringBuilder sb = new StringBuilder();
        sb.append("================================================================================\n");
        sb.append(String.format(" WAREHOUSE PICK SLIP : %-22s  WAREHOUSE : %s\n", slip.getPickSlipNumber(), slip.getWarehouseId()));
        sb.append(String.format(" TENANT              : %-22s  GENERATED : %s\n", slip.getTenantId(), ts));
        sb.append(String.format(" PICKER ID / NAME    : %-22s  DROP ZONE : %s\n",
                safeStr(slip.getAssignedPickerId(), "ANY_PICKER"), slip.getTargetStagingOrPackStation()));
        sb.append(String.format(" WAVE / ORDER        : %-22s  TOTALS    : %d Lines / %.2f Units\n",
                safeStr(slip.getWaveNumber(), safeStr(slip.getOrderNumber(), "DIRECT")),
                slip.getTotalPickLines(), slip.getTotalUnitsToPick()));
        sb.append("================================================================================\n");
        sb.append(" SEQ | LOCATION CODE   | LPN / TOTE      | SKU CODE             | QTY    | [ ]\n");
        sb.append("--------------------------------------------------------------------------------\n");

        for (PickSlipLine line : slip.getLines()) {
            sb.append(String.format(" %3d | %-15s | %-15s | %-20s | %6.2f | [ ]\n",
                    line.getWalkSequence(),
                    truncate(line.getLocationCode(), 15),
                    truncate(line.getSourceLpn(), 15),
                    truncate(line.getSkuCode(), 20),
                    line.getQuantityToPick()));
            if (!line.getLotNumber().isBlank() || !line.getOrderNumber().isBlank()) {
                sb.append(String.format("     | Order: %-14s | Lot: %-12s | Exp: %-10s\n",
                        truncate(line.getOrderNumber(), 14),
                        truncate(safeStr(line.getLotNumber(), "NONE"), 12),
                        truncate(safeStr(line.getExpiryDate(), "N/A"), 10)));
            }
        }
        sb.append("================================================================================\n");
        sb.append(" PICKER SIGN-OFF: ______________________   DROP-OFF VERIFIED: __________________\n");
        return sb.toString();
    }

    private double resolvePickQuantity(Document doc) {
        for (String key : List.of("targetQty", "requestedQty", "quantityToPick", "allocatedQty", "quantity")) {
            Object val = doc.get(key);
            if (val != null) {
                try {
                    double parsed = Double.parseDouble(String.valueOf(val));
                    if (parsed > 0.0) return parsed;
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return 1.0;
    }

    private int priorityRank(String priority) {
        return switch (priority.toUpperCase()) {
            case "URGENT", "CRITICAL" -> 1;
            case "HIGH" -> 2;
            case "NORMAL" -> 3;
            default -> 4;
        };
    }

    private int extractAisleNumber(String locationCode) {
        if (locationCode == null || locationCode.isBlank()) return 1;
        String upper = locationCode.toUpperCase();
        int idx = upper.indexOf("-A");
        if (idx >= 0 && idx + 2 < upper.length()) {
            String digits = upper.substring(idx + 2).replaceAll("^([0-9]+).*", "$1");
            try { return Integer.parseInt(digits); } catch (NumberFormatException ignored) {}
        }
        return 1;
    }

    private String inferAisleCode(String locationCode) {
        return String.format("A%02d", extractAisleNumber(locationCode));
    }

    private String str(Object val) {
        return (val != null && !"null".equalsIgnoreCase(String.valueOf(val))) ? String.valueOf(val).trim() : "";
    }

    private String safeStr(String val, String fallback) {
        return (val != null && !val.isBlank()) ? val.trim() : fallback;
    }

    private String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) throw new IllegalArgumentException("X-Warehouse-Id header is required");
        return wh;
    }
}