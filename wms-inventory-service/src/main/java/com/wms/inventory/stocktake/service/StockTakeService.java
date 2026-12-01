package com.wms.inventory.stocktake.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.inventory.stock.dto.StockBlockRequest;
import com.wms.inventory.stock.model.InventoryBalance;
import com.wms.inventory.stock.repository.InventoryBalanceRepository;
import com.wms.inventory.stock.service.InventoryManagementService;
import com.wms.inventory.stocktake.dto.AddFoundStockTagRequest;
import com.wms.inventory.stocktake.dto.CreateStockTakeCampaignRequest;
import com.wms.inventory.stocktake.dto.ReconcileAndPostStockTakeRequest;
import com.wms.inventory.stocktake.dto.SubmitZoneSheetCountsRequest;
import com.wms.inventory.stocktake.dto.SubmitZoneSheetCountsRequest.TagCountInput;
import com.wms.inventory.stocktake.dto.ZoneSheetWorksheetView;
import com.wms.inventory.stocktake.dto.ZoneSheetWorksheetView.WorksheetTag;
import com.wms.inventory.stocktake.model.StockTakeCampaign;
import com.wms.inventory.stocktake.model.StockTakeTagLine;
import com.wms.inventory.stocktake.model.StockTakeZoneSheet;
import com.wms.inventory.stocktake.repository.StockTakeCampaignRepository;
import com.wms.inventory.stocktake.repository.StockTakeZoneSheetRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class StockTakeService {

    private static final String INVENTORY_MOVEMENTS_TOPIC = "wms.inventory.movements";

    private final StockTakeCampaignRepository campaignRepository;
    private final StockTakeZoneSheetRepository sheetRepository;
    private final InventoryBalanceRepository balanceRepository;
    private final InventoryManagementService inventoryService;
    private final OutboxPublisher outboxPublisher;

    /**
     * Launches a wall-to-wall or multi-zone Stock Take Campaign:
     * 1. Snapshots all matching live InventoryBalance records and groups them into parallel Zone Sheets.
     * 2. Optionally freezes availableQty across all snapshotted bins with STOCK_TAKE_FREEZE holds.
     * 3. Emits STOCK_TAKE_CAMPAIGN_STARTED to wms.inventory.movements.
     */
    @Transactional
    public StockTakeCampaign launchCampaign(CreateStockTakeCampaignRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String campaignNumber = (req.getCampaignNumber() != null && !req.getCampaignNumber().isBlank())
                ? req.getCampaignNumber().trim()
                : "ST-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        campaignRepository.findByTenantIdAndWarehouseIdAndCampaignNumber(tenantId, warehouseId, campaignNumber)
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Stock take campaign already exists: " + campaignNumber);
                });

        List<InventoryBalance> candidates = balanceRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId).stream()
                .filter(b -> b.getOnHandQty() != null && b.getOnHandQty() > 0.0)
                .filter(b -> req.getOwnerCustomerCode() == null || req.getOwnerCustomerCode().isBlank()
                        || req.getOwnerCustomerCode().equalsIgnoreCase(b.getOwnerCustomerCode()))
                .filter(b -> req.getZoneCodes() == null || req.getZoneCodes().isEmpty()
                        || req.getZoneCodes().stream().anyMatch(z -> z.equalsIgnoreCase(deriveZoneCode(b.getLocationCode()))))
                .sorted(Comparator
                        .comparing(InventoryBalance::getLocationCode)
                        .thenComparing(InventoryBalance::getLpn)
                        .thenComparing(InventoryBalance::getSkuCode))
                .toList();

        if (candidates.isEmpty()) {
            throw new IllegalStateException(
                    "No active inventory balances found to snapshot for Stock Take campaign in warehouse " + warehouseId);
        }

        // Group balances by derived zoneCode so each zone gets its own parallel counting sheet
        Map<String, List<InventoryBalance>> byZone = candidates.stream()
                .collect(Collectors.groupingBy(
                        b -> deriveZoneCode(b.getLocationCode()),
                        LinkedHashMap::new,
                        Collectors.toList()
                ));

        Map<String, Double> unitCosts = req.getUnitCostBySku() != null ? req.getUnitCostBySku() : Map.of();
        Map<String, String> teamAMap = req.getTeamAByZone() != null ? req.getTeamAByZone() : Map.of();
        Map<String, String> teamBMap = req.getTeamBByZone() != null ? req.getTeamBByZone() : Map.of();

        List<StockTakeZoneSheet> createdSheets = new ArrayList<>();
        int globalTagCounter = 1;

        for (Map.Entry<String, List<InventoryBalance>> entry : byZone.entrySet()) {
            String zoneCode = entry.getKey();
            List<StockTakeTagLine> tags = new ArrayList<>();
            int localSeq = 1;

            for (InventoryBalance bal : entry.getValue()) {
                double onHand = bal.getOnHandQty() != null ? bal.getOnHandQty() : 0.0;
                double avail = bal.getAvailableQty() != null ? bal.getAvailableQty() : 0.0;
                double res = bal.getReservedQty() != null ? bal.getReservedQty() : 0.0;
                double blk = bal.getBlockedQty() != null ? bal.getBlockedQty() : 0.0;
                double frozen = 0.0;

                if (req.isFreezeInventoryDuringCampaign() && avail > 0.0) {
                    StockBlockRequest blockReq = new StockBlockRequest();
                    blockReq.setLocationCode(bal.getLocationCode());
                    blockReq.setLpn(bal.getLpn());
                    blockReq.setSkuCode(bal.getSkuCode());
                    blockReq.setLotNumber(bal.getLotNumber());
                    blockReq.setQuantity(avail);
                    blockReq.setHoldStatus("STOCK_TAKE_FREEZE");
                    blockReq.setReasonCode("FROZEN_FOR_" + campaignNumber);
                    blockReq.setOperatorId("STOCK_TAKE_ENGINE");
                    inventoryService.blockStock(blockReq);
                    frozen = avail;
                }

                tags.add(StockTakeTagLine.builder()
                        .tagNumber(String.format("TAG-%05d", globalTagCounter++))
                        .tagSequence(localSeq++)
                        .tagSource("BOOK_SNAPSHOT")
                        .zoneCode(zoneCode)
                        .locationCode(bal.getLocationCode())
                        .lpn(bal.getLpn())
                        .skuCode(bal.getSkuCode())
                        .uom(bal.getUom())
                        .lotNumber(bal.getLotNumber())
                        .bookOnHandQty(onHand)
                        .bookAvailableQty(avail)
                        .bookReservedQty(res)
                        .bookBlockedQty(blk)
                        .frozenQty(frozen)
                        .unitCost(unitCosts.getOrDefault(bal.getSkuCode(), 0.0))
                        .tagStatus("PENDING")
                        .build());
            }

            StockTakeZoneSheet sheet = new StockTakeZoneSheet();
            sheet.setTenantId(tenantId);
            sheet.setWarehouseId(warehouseId);
            sheet.setSheetNumber(campaignNumber + "-" + zoneCode);
            sheet.setCampaignNumber(campaignNumber);
            sheet.setZoneCode(zoneCode);
            sheet.setOwnerCustomerCode(req.getOwnerCustomerCode());
            sheet.setBlindCount(req.isBlindCount());
            sheet.setDoubleBlindRequired(req.isDoubleBlindTeamCount());
            sheet.setAssignedTeamAOperatorId(teamAMap.get(zoneCode));
            sheet.setAssignedTeamBOperatorId(teamBMap.get(zoneCode));
            sheet.setTags(tags);
            sheet.setStatus("OPEN");
            recalculateSheetMetrics(sheet);

            createdSheets.add(sheetRepository.save(sheet));
        }

        StockTakeCampaign campaign = new StockTakeCampaign();
        campaign.setTenantId(tenantId);
        campaign.setWarehouseId(warehouseId);
        campaign.setCampaignNumber(campaignNumber);
        campaign.setCampaignName(req.getCampaignName().trim());
        campaign.setCampaignScope(req.getCampaignScope() != null ? req.getCampaignScope().trim().toUpperCase() : "WALL_TO_WALL");
        campaign.setOwnerCustomerCode(req.getOwnerCustomerCode());
        campaign.setIncludedZoneCodes(new ArrayList<>(byZone.keySet()));
        campaign.setSheetNumbers(createdSheets.stream().map(StockTakeZoneSheet::getSheetNumber).toList());
        campaign.setFreezeInventoryDuringCampaign(req.isFreezeInventoryDuringCampaign());
        campaign.setBlindCount(req.isBlindCount());
        campaign.setDoubleBlindTeamCount(req.isDoubleBlindTeamCount());
        campaign.setAllowFoundStockTags(req.isAllowFoundStockTags());
        campaign.setScheduledDate(req.getScheduledDate() != null ? req.getScheduledDate() : LocalDate.now());
        campaign.setCurrency(req.getCurrency() != null ? req.getCurrency() : "INR");
        campaign.setInitiatedByOperatorId(req.getInitiatedByOperatorId());
        campaign.setFrozenAt(req.isFreezeInventoryDuringCampaign() ? Instant.now() : null);
        campaign.setStatus("FROZEN_IN_PROGRESS");
        campaign.setCustomAttributes(req.getCustomAttributes());

        recalculateCampaignMetrics(campaign, createdSheets);
        StockTakeCampaign saved = campaignRepository.save(campaign);

        outboxPublisher.recordEvent(
                tenantId,
                "StockTakeCampaign",
                saved.getId(),
                "STOCK_TAKE_CAMPAIGN_STARTED",
                INVENTORY_MOVEMENTS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("campaignNumber", saved.getCampaignNumber()),
                        Map.entry("campaignScope", saved.getCampaignScope()),
                        Map.entry("totalZoneSheets", saved.getTotalZoneSheets()),
                        Map.entry("totalTagsCount", saved.getTotalTagsCount()),
                        Map.entry("totalBookUnits", saved.getTotalBookUnits()),
                        Map.entry("frozen", saved.isFreezeInventoryDuringCampaign())
                )
        );
        return saved;
    }

    /**
     * Returns an RF handheld worksheet for a zone sheet, hiding book quantities when blindCount is enabled.
     */
    public ZoneSheetWorksheetView getZoneSheetWorksheet(String sheetNumber) {
        StockTakeZoneSheet sheet = getBySheetNumber(sheetNumber);
        List<WorksheetTag> tags = sheet.getTags().stream()
                .map(t -> WorksheetTag.builder()
                        .tagNumber(t.getTagNumber())
                        .tagSource(t.getTagSource())
                        .locationCode(t.getLocationCode())
                        .lpn(t.getLpn())
                        .skuCode(t.getSkuCode())
                        .uom(t.getUom())
                        .lotNumber(t.getLotNumber())
                        .tagStatus(t.getTagStatus())
                        .expectedBookQty(sheet.isBlindCount() ? null : t.getBookOnHandQty())
                        .teamACountedQty(t.getTeamACountedQty())
                        .teamBCountedQty(t.getTeamBCountedQty())
                        .recountQty(t.getRecountQty())
                        .build())
                .toList();

        return ZoneSheetWorksheetView.builder()
                .campaignNumber(sheet.getCampaignNumber())
                .sheetNumber(sheet.getSheetNumber())
                .zoneCode(sheet.getZoneCode())
                .blindCount(sheet.isBlindCount())
                .doubleBlindRequired(sheet.isDoubleBlindRequired())
                .status(sheet.getStatus())
                .tags(tags)
                .build();
    }

    /**
     * Submits physical counts for a Zone Sheet (Pass types: TEAM_A, TEAM_B, or RECOUNT).
     * When doubleBlindRequired == true, automatically flags any tag where Team A != Team B as TEAM_MISMATCH_RECOUNT.
     */
    @Transactional
    public StockTakeZoneSheet submitZoneSheetCounts(String sheetNumber, SubmitZoneSheetCountsRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        StockTakeZoneSheet sheet = getBySheetNumber(sheetNumber);
        StockTakeCampaign campaign = getByCampaignNumber(sheet.getCampaignNumber());

        if ("POSTED_TO_LEDGER".equals(campaign.getStatus()) || "CANCELLED".equals(campaign.getStatus())) {
            throw new IllegalStateException("Cannot submit counts to closed campaign: " + campaign.getStatus());
        }

        String passType = (req.getCountPassType() != null && !req.getCountPassType().isBlank())
                ? req.getCountPassType().trim().toUpperCase()
                : "TEAM_A";
        Instant now = Instant.now();

        if (sheet.getStartedAt() == null) {
            sheet.setStartedAt(now);
        }

        for (TagCountInput input : req.getTagCounts()) {
            StockTakeTagLine tag = sheet.getTags().stream()
                    .filter(t -> t.getTagNumber().equalsIgnoreCase(input.getTagNumber().trim()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Tag " + input.getTagNumber() + " not found on sheet " + sheetNumber));

            if (!tag.getLocationCode().equalsIgnoreCase(input.getScannedLocationCode().trim())) {
                throw new IllegalArgumentException(String.format(
                        "Location scan mismatch on %s: expected %s, scanned %s",
                        tag.getTagNumber(), tag.getLocationCode(), input.getScannedLocationCode()
                ));
            }
            if (!tag.getLpn().equalsIgnoreCase(input.getScannedLpn().trim())) {
                throw new IllegalArgumentException(String.format(
                        "LPN scan mismatch on %s: expected %s, scanned %s",
                        tag.getTagNumber(), tag.getLpn(), input.getScannedLpn()
                ));
            }

            switch (passType) {
                case "TEAM_B" -> {
                    tag.setTeamBCountedQty(input.getCountedQty());
                    tag.setTeamBOperatorId(req.getOperatorId());
                    tag.setTeamBCountedAt(now);
                }
                case "RECOUNT" -> {
                    tag.setRecountQty(input.getCountedQty());
                    tag.setRecountedByOperatorId(req.getOperatorId());
                    tag.setRecountedAt(now);
                }
                default -> {
                    tag.setTeamACountedQty(input.getCountedQty());
                    tag.setTeamAOperatorId(req.getOperatorId());
                    tag.setTeamACountedAt(now);
                }
            }

            evaluateTagState(tag, sheet.isDoubleBlindRequired(), passType);

            if (input.getDiscrepancyReasonCode() != null && !input.getDiscrepancyReasonCode().isBlank()) {
                tag.setDiscrepancyReasonCode(input.getDiscrepancyReasonCode().trim().toUpperCase());
            } else if (tag.getVarianceQty() != null) {
                if ("FOUND_UNRECORDED".equals(tag.getTagSource())) {
                    tag.setDiscrepancyReasonCode("FOUND_UNRECORDED_STOCK");
                } else {
                    tag.setDiscrepancyReasonCode(Math.abs(tag.getVarianceQty()) < 0.001 ? "EXACT_MATCH" : "PHYSICAL_VARIANCE");
                }
            }
            if (input.getRemarks() != null) {
                tag.setRemarks(input.getRemarks());
            }
        }

        recalculateSheetMetrics(sheet);

        boolean anyNeedsRecount = sheet.getTags().stream()
                .anyMatch(t -> "TEAM_MISMATCH_RECOUNT".equals(t.getTagStatus()));
        boolean allTagsDone = sheet.getTags().stream()
                .allMatch(t -> "COUNTED".equals(t.getTagStatus())
                        || "RECOUNTED".equals(t.getTagStatus())
                        || "RECONCILED".equals(t.getTagStatus()));

        if (anyNeedsRecount) {
            sheet.setStatus("RECOUNT_REQUIRED");
        } else if (allTagsDone) {
            sheet.setStatus("SUBMITTED");
            sheet.setSubmittedAt(now);
        } else {
            sheet.setStatus("COUNTING_IN_PROGRESS");
        }

        StockTakeZoneSheet savedSheet = sheetRepository.save(sheet);

        // Refresh campaign rollup KPIs
        List<StockTakeZoneSheet> allSheets = sheetRepository
                .findByTenantIdAndWarehouseIdAndCampaignNumber(tenantId, warehouseId, campaign.getCampaignNumber());
        recalculateCampaignMetrics(campaign, allSheets);
        if (allSheets.stream().allMatch(s -> "SUBMITTED".equals(s.getStatus()) || "RECONCILED".equals(s.getStatus()))) {
            campaign.setStatus("PENDING_RECONCILIATION");
        }
        campaignRepository.save(campaign);

        if ("SUBMITTED".equals(savedSheet.getStatus())) {
            outboxPublisher.recordEvent(
                    tenantId,
                    "StockTakeZoneSheet",
                    savedSheet.getId(),
                    "STOCK_TAKE_SHEET_SUBMITTED",
                    INVENTORY_MOVEMENTS_TOPIC,
                    Map.ofEntries(
                            Map.entry("tenantId", tenantId),
                            Map.entry("warehouseId", warehouseId),
                            Map.entry("campaignNumber", savedSheet.getCampaignNumber()),
                            Map.entry("sheetNumber", savedSheet.getSheetNumber()),
                            Map.entry("zoneCode", savedSheet.getZoneCode()),
                            Map.entry("discrepancyTags", savedSheet.getDiscrepancyTags()),
                            Map.entry("sheetNetVarianceQty", savedSheet.getSheetNetVarianceQty()),
                            Map.entry("submittedBy", req.getOperatorId())
                    )
            );
        }

        return savedSheet;
    }

    /**
     * Registers physical inventory discovered in a zone during counting that had no system book record.
     */
    @Transactional
    public StockTakeZoneSheet addFoundUnrecordedTag(String sheetNumber, AddFoundStockTagRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        StockTakeZoneSheet sheet = getBySheetNumber(sheetNumber);
        StockTakeCampaign campaign = getByCampaignNumber(sheet.getCampaignNumber());

        if (!campaign.isAllowFoundStockTags()) {
            throw new IllegalStateException("Found/unrecorded stock tags are disabled on campaign " + campaign.getCampaignNumber());
        }
        if ("POSTED_TO_LEDGER".equals(campaign.getStatus()) || "CANCELLED".equals(campaign.getStatus())) {
            throw new IllegalStateException("Cannot add found tags to closed campaign: " + campaign.getStatus());
        }

        int nextSeq = sheet.getTags().size() + 1;
        String tagNo = "TAG-FND-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        double unitCost = req.getUnitCost() != null ? req.getUnitCost() : 0.0;

        StockTakeTagLine foundTag = StockTakeTagLine.builder()
                .tagNumber(tagNo)
                .tagSequence(nextSeq)
                .tagSource("FOUND_UNRECORDED")
                .zoneCode(sheet.getZoneCode())
                .locationCode(req.getLocationCode().trim())
                .lpn(req.getLpn().trim())
                .skuCode(req.getSkuCode().trim())
                .uom(req.getUom() != null ? req.getUom().trim().toUpperCase() : "EACH")
                .lotNumber(req.getLotNumber() != null && !req.getLotNumber().isBlank() ? req.getLotNumber().trim() : "NONE")
                .bookOnHandQty(0.0)
                .bookAvailableQty(0.0)
                .bookReservedQty(0.0)
                .bookBlockedQty(0.0)
                .frozenQty(0.0)
                .teamACountedQty(req.getCountedQty())
                .teamAOperatorId(req.getOperatorId())
                .teamACountedAt(Instant.now())
                .reconciledPhysicalQty(req.getCountedQty())
                .varianceQty(req.getCountedQty())
                .unitCost(unitCost)
                .varianceFinancialValue(Math.round((req.getCountedQty() * unitCost) * 100.0) / 100.0)
                .discrepancyReasonCode("FOUND_UNRECORDED_STOCK")
                .remarks(req.getRemarks())
                .tagStatus("COUNTED")
                .build();

        sheet.getTags().add(foundTag);
        recalculateSheetMetrics(sheet);
        StockTakeZoneSheet savedSheet = sheetRepository.save(sheet);

        List<StockTakeZoneSheet> allSheets = sheetRepository
                .findByTenantIdAndWarehouseIdAndCampaignNumber(tenantId, warehouseId, campaign.getCampaignNumber());
        recalculateCampaignMetrics(campaign, allSheets);
        campaignRepository.save(campaign);

        return savedSheet;
    }

    /**
     * Controller / Supervisor reconciliation and ledger posting action:
     * - REQUEST_RECOUNT: flags specified discrepancy tags for recount
     * - POST_ADJUSTMENTS_TO_LEDGER: unfreezes all frozen bins, posts all variances (gains, shrinkages, and found stock)
     *   into InventoryBalance & InventoryTransaction (STOCK_TAKE), and closes the campaign
     * - CLOSE_WITHOUT_ADJUSTMENTS: unfreezes all frozen bins and closes without altering book balances
     */
    @Transactional
    public StockTakeCampaign reconcileAndPostCampaign(String campaignNumber, ReconcileAndPostStockTakeRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        StockTakeCampaign campaign = getByCampaignNumber(campaignNumber);
        if ("POSTED_TO_LEDGER".equals(campaign.getStatus()) || "CANCELLED".equals(campaign.getStatus())) {
            throw new IllegalStateException("Stock take campaign is already closed: " + campaign.getStatus());
        }

        List<StockTakeZoneSheet> sheets = sheetRepository
                .findByTenantIdAndWarehouseIdAndCampaignNumber(tenantId, warehouseId, campaignNumber);

        String action = req.getAction().trim().toUpperCase();

        if ("REQUEST_RECOUNT".equals(action)) {
            List<String> targetTags = req.getTagNumbersToRecount();
            int flagged = 0;
            for (StockTakeZoneSheet sheet : sheets) {
                boolean sheetModified = false;
                for (StockTakeTagLine tag : sheet.getTags()) {
                    boolean shouldFlag = (targetTags != null && !targetTags.isEmpty())
                            ? targetTags.stream().anyMatch(t -> t.equalsIgnoreCase(tag.getTagNumber()))
                            : (tag.getVarianceQty() != null && Math.abs(tag.getVarianceQty()) > 0.001);
                    if (shouldFlag) {
                        tag.setTagStatus("TEAM_MISMATCH_RECOUNT");
                        sheetModified = true;
                        flagged++;
                    }
                }
                if (sheetModified) {
                    sheet.setStatus("RECOUNT_REQUIRED");
                    sheetRepository.save(sheet);
                }
            }
            if (flagged == 0) {
                throw new IllegalArgumentException("No tags matched recount criteria");
            }
            campaign.setStatus("FROZEN_IN_PROGRESS");
            campaign.setSignOffRemarks(req.getSignOffRemarks());
            return campaignRepository.save(campaign);
        }

        boolean postAdjustments = switch (action) {
            case "POST_ADJUSTMENTS_TO_LEDGER" -> true;
            case "CLOSE_WITHOUT_ADJUSTMENTS" -> false;
            default -> throw new IllegalArgumentException("Unsupported reconciliation action: " + action);
        };

        boolean allSheetsSubmitted = sheets.stream()
                .allMatch(s -> "SUBMITTED".equals(s.getStatus()) || "RECONCILED".equals(s.getStatus()));
        if (!allSheetsSubmitted && !req.isAllowPartialCampaignClose()) {
            throw new IllegalStateException(
                    "All zone sheets must be SUBMITTED before posting. Set allowPartialCampaignClose=true to override.");
        }

        Instant now = Instant.now();

        for (StockTakeZoneSheet sheet : sheets) {
            for (StockTakeTagLine tag : sheet.getTags()) {
                // 1. Release STOCK_TAKE_FREEZE hold if this bin was frozen at campaign launch
                if (campaign.isFreezeInventoryDuringCampaign() && tag.getFrozenQty() != null && tag.getFrozenQty() > 0.0) {
                    StockBlockRequest unblockReq = new StockBlockRequest();
                    unblockReq.setLocationCode(tag.getLocationCode());
                    unblockReq.setLpn(tag.getLpn());
                    unblockReq.setSkuCode(tag.getSkuCode());
                    unblockReq.setLotNumber(tag.getLotNumber());
                    unblockReq.setQuantity(tag.getFrozenQty());
                    unblockReq.setReasonCode("STOCK_TAKE_COMPLETED_" + campaignNumber);
                    unblockReq.setOperatorId("STOCK_TAKE_ENGINE");
                    inventoryService.unblockStock(unblockReq);
                    tag.setFrozenQty(0.0);
                }

                // 2. Post variance to InventoryBalance & STOCK_TAKE ledger if approved
                double variance = tag.getVarianceQty() != null ? tag.getVarianceQty() : 0.0;
                if (postAdjustments && tag.getReconciledPhysicalQty() != null && Math.abs(variance) > 0.001) {
                    inventoryService.applyStockTakeAdjustment(
                            campaignNumber,
                            tag.getLocationCode(),
                            tag.getLpn(),
                            tag.getSkuCode(),
                            tag.getUom(),
                            tag.getLotNumber(),
                            variance,
                            tag.getDiscrepancyReasonCode(),
                            req.getControllerId()
                    );
                    tag.setTagStatus("POSTED");
                } else {
                    tag.setTagStatus(postAdjustments ? "POSTED" : "WRITTEN_OFF_NO_POST");
                }
            }
            sheet.setStatus("RECONCILED");
            recalculateSheetMetrics(sheet);
            sheetRepository.save(sheet);
        }

        recalculateCampaignMetrics(campaign, sheets);
        campaign.setReconciledAt(now);
        campaign.setApprovedByControllerId(req.getControllerId());
        campaign.setPostedAt(now);
        campaign.setSignOffRemarks(req.getSignOffRemarks());
        campaign.setStatus("POSTED_TO_LEDGER");

        StockTakeCampaign saved = campaignRepository.save(campaign);

        outboxPublisher.recordEvent(
                tenantId,
                "StockTakeCampaign",
                saved.getId(),
                "STOCK_TAKE_POSTED",
                INVENTORY_MOVEMENTS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("campaignNumber", saved.getCampaignNumber()),
                        Map.entry("adjustmentsPosted", postAdjustments),
                        Map.entry("totalBookUnits", saved.getTotalBookUnits()),
                        Map.entry("totalPhysicalCountedUnits", saved.getTotalPhysicalCountedUnits()),
                        Map.entry("netVarianceUnits", saved.getNetVarianceUnits()),
                        Map.entry("netVarianceFinancialValue", saved.getNetVarianceFinancialValue()),
                        Map.entry("overallInventoryAccuracyPct", saved.getOverallInventoryAccuracyPct()),
                        Map.entry("approvedBy", req.getControllerId())
                )
        );
        return saved;
    }

    @Transactional
    public StockTakeCampaign cancelCampaign(String campaignNumber, String reason) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        StockTakeCampaign campaign = getByCampaignNumber(campaignNumber);
        if ("POSTED_TO_LEDGER".equals(campaign.getStatus())) {
            throw new IllegalStateException("Cannot cancel an already posted stock take campaign");
        }

        List<StockTakeZoneSheet> sheets = sheetRepository
                .findByTenantIdAndWarehouseIdAndCampaignNumber(tenantId, warehouseId, campaignNumber);

        for (StockTakeZoneSheet sheet : sheets) {
            if (campaign.isFreezeInventoryDuringCampaign()) {
                for (StockTakeTagLine tag : sheet.getTags()) {
                    if (tag.getFrozenQty() != null && tag.getFrozenQty() > 0.0) {
                        StockBlockRequest unblockReq = new StockBlockRequest();
                        unblockReq.setLocationCode(tag.getLocationCode());
                        unblockReq.setLpn(tag.getLpn());
                        unblockReq.setSkuCode(tag.getSkuCode());
                        unblockReq.setLotNumber(tag.getLotNumber());
                        unblockReq.setQuantity(tag.getFrozenQty());
                        unblockReq.setReasonCode("STOCK_TAKE_CANCELLED_" + campaignNumber);
                        unblockReq.setOperatorId("STOCK_TAKE_ENGINE");
                        inventoryService.unblockStock(unblockReq);
                        tag.setFrozenQty(0.0);
                    }
                }
            }
            sheet.setStatus("CANCELLED");
            sheetRepository.save(sheet);
        }

        campaign.setStatus("CANCELLED");
        campaign.setCancelReason(reason != null && !reason.isBlank() ? reason : "Campaign cancelled");
        return campaignRepository.save(campaign);
    }

    public StockTakeCampaign getByCampaignNumber(String campaignNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return campaignRepository.findByTenantIdAndWarehouseIdAndCampaignNumber(tenantId, warehouseId, campaignNumber)
                .orElseThrow(() -> new IllegalArgumentException("Stock take campaign not found: " + campaignNumber));
    }

    public List<StockTakeCampaign> listCampaigns(String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return campaignRepository.findByTenantIdAndWarehouseIdAndStatus(tenantId, warehouseId, status.toUpperCase());
        }
        return campaignRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    public StockTakeZoneSheet getBySheetNumber(String sheetNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return sheetRepository.findByTenantIdAndWarehouseIdAndSheetNumber(tenantId, warehouseId, sheetNumber)
                .orElseThrow(() -> new IllegalArgumentException("Stock take zone sheet not found: " + sheetNumber));
    }

    public List<StockTakeZoneSheet> listCampaignSheets(String campaignNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return sheetRepository.findByTenantIdAndWarehouseIdAndCampaignNumber(tenantId, warehouseId, campaignNumber);
    }

    // --- Helpers ---

    private void evaluateTagState(StockTakeTagLine tag, boolean doubleBlindRequired, String passType) {
        Double effectiveQty = null;

        if ("RECOUNT".equals(passType) && tag.getRecountQty() != null) {
            effectiveQty = tag.getRecountQty();
            tag.setTagStatus("RECOUNTED");
        } else if (doubleBlindRequired) {
            if (tag.getTeamACountedQty() != null && tag.getTeamBCountedQty() != null) {
                if (Math.abs(tag.getTeamACountedQty() - tag.getTeamBCountedQty()) <= 0.001) {
                    effectiveQty = tag.getTeamACountedQty();
                    tag.setTagStatus("COUNTED");
                } else {
                    tag.setTagStatus("TEAM_MISMATCH_RECOUNT");
                }
            } else {
                tag.setTagStatus("PENDING");
            }
        } else if (tag.getTeamACountedQty() != null) {
            effectiveQty = tag.getTeamACountedQty();
            tag.setTagStatus("COUNTED");
        }

        if (effectiveQty != null) {
            tag.setReconciledPhysicalQty(effectiveQty);
            double bookQty = tag.getBookOnHandQty() != null ? tag.getBookOnHandQty() : 0.0;
            double variance = Math.round((effectiveQty - bookQty) * 1000.0) / 1000.0;
            double unitCost = tag.getUnitCost() != null ? tag.getUnitCost() : 0.0;

            tag.setVarianceQty(variance);
            tag.setVarianceFinancialValue(Math.round((variance * unitCost) * 100.0) / 100.0);
        }
    }

    private void recalculateSheetMetrics(StockTakeZoneSheet sheet) {
        int completed = (int) sheet.getTags().stream()
                .filter(t -> t.getReconciledPhysicalQty() != null)
                .count();
        int discrepancies = (int) sheet.getTags().stream()
                .filter(t -> t.getVarianceQty() != null && Math.abs(t.getVarianceQty()) > 0.001)
                .count();
        double bookQty = sheet.getTags().stream()
                .mapToDouble(t -> t.getBookOnHandQty() != null ? t.getBookOnHandQty() : 0.0)
                .sum();
        double countedQty = sheet.getTags().stream()
                .mapToDouble(t -> t.getReconciledPhysicalQty() != null ? t.getReconciledPhysicalQty() : 0.0)
                .sum();
        double netVar = sheet.getTags().stream()
                .mapToDouble(t -> t.getVarianceQty() != null ? t.getVarianceQty() : 0.0)
                .sum();
        double finVar = sheet.getTags().stream()
                .mapToDouble(t -> t.getVarianceFinancialValue() != null ? t.getVarianceFinancialValue() : 0.0)
                .sum();

        sheet.setTotalTags(sheet.getTags().size());
        sheet.setCompletedTags(completed);
        sheet.setDiscrepancyTags(discrepancies);
        sheet.setSheetBookQty(Math.round(bookQty * 1000.0) / 1000.0);
        sheet.setSheetCountedQty(Math.round(countedQty * 1000.0) / 1000.0);
        sheet.setSheetNetVarianceQty(Math.round(netVar * 1000.0) / 1000.0);
        sheet.setSheetFinancialVarianceValue(Math.round(finVar * 100.0) / 100.0);
    }

    private void recalculateCampaignMetrics(StockTakeCampaign campaign, List<StockTakeZoneSheet> sheets) {
        int completedSheets = (int) sheets.stream()
                .filter(s -> "SUBMITTED".equals(s.getStatus()) || "RECONCILED".equals(s.getStatus()))
                .count();

        int totalTags = 0;
        int discrepancyTags = 0;
        int foundTags = 0;
        double bookUnits = 0.0;
        double countedUnits = 0.0;
        double gainUnits = 0.0;
        double shrinkageUnits = 0.0;
        double netFinVal = 0.0;

        for (StockTakeZoneSheet sheet : sheets) {
            for (StockTakeTagLine tag : sheet.getTags()) {
                totalTags++;
                if ("FOUND_UNRECORDED".equals(tag.getTagSource())) {
                    foundTags++;
                }
                bookUnits += tag.getBookOnHandQty() != null ? tag.getBookOnHandQty() : 0.0;
                countedUnits += tag.getReconciledPhysicalQty() != null ? tag.getReconciledPhysicalQty() : 0.0;

                double var = tag.getVarianceQty() != null ? tag.getVarianceQty() : 0.0;
                if (Math.abs(var) > 0.001) {
                    discrepancyTags++;
                    if (var > 0.0) {
                        gainUnits += var;
                    } else {
                        shrinkageUnits += Math.abs(var);
                    }
                }
                netFinVal += tag.getVarianceFinancialValue() != null ? tag.getVarianceFinancialValue() : 0.0;
            }
        }

        double netUnits = gainUnits - shrinkageUnits;
        double accuracy = totalTags > 0
                ? ((double) (totalTags - discrepancyTags) / totalTags) * 100.0
                : 100.0;

        campaign.setTotalZoneSheets(sheets.size());
        campaign.setCompletedZoneSheets(completedSheets);
        campaign.setTotalTagsCount(totalTags);
        campaign.setDiscrepancyTagsCount(discrepancyTags);
        campaign.setFoundUnrecordedTagsCount(foundTags);
        campaign.setTotalBookUnits(Math.round(bookUnits * 1000.0) / 1000.0);
        campaign.setTotalPhysicalCountedUnits(Math.round(countedUnits * 1000.0) / 1000.0);
        campaign.setTotalGainUnits(Math.round(gainUnits * 1000.0) / 1000.0);
        campaign.setTotalShrinkageUnits(Math.round(shrinkageUnits * 1000.0) / 1000.0);
        campaign.setNetVarianceUnits(Math.round(netUnits * 1000.0) / 1000.0);
        campaign.setNetVarianceFinancialValue(Math.round(netFinVal * 100.0) / 100.0);
        campaign.setOverallInventoryAccuracyPct(Math.round(accuracy * 100.0) / 100.0);
    }

    private String deriveZoneCode(String locationCode) {
        if (locationCode == null || locationCode.isBlank()) {
            return "ZONE_GENERAL";
        }
        int dashIdx = locationCode.indexOf('-');
        return dashIdx > 0 ? locationCode.substring(0, dashIdx) : locationCode;
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }
}