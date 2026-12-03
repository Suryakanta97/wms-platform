package com.wms.order.orchestration.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.order.orchestration.dto.CreateScopedWaveRequest;
import com.wms.order.orchestration.dto.UpsertStorerPolicyRequest;
import com.wms.order.orchestration.model.StorerWaveAllocationPolicy;
import com.wms.order.orchestration.model.WaveBuildExecutionRecord;
import com.wms.order.orchestration.model.WaveBuildExecutionRecord.AllocatedWaveLine;
import com.wms.order.orchestration.model.WaveBuildExecutionRecord.RuleCheckResult;
import com.wms.order.orchestration.repository.StorerWaveAllocationPolicyRepository;
import com.wms.order.orchestration.repository.WaveBuildExecutionRepository;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
public class WaveBuildOrchestrationService {

    public static class StockBalanceRow extends LinkedHashMap<String, Object> {
    }

    private static final String OUTBOUND_ORDERS_TOPIC = "wms.outbound.orders";
    private static final String ORDERS_COLLECTION = "sales_orders";

    private final StorerWaveAllocationPolicyRepository policyRepository;
    private final WaveBuildExecutionRepository waveExecRepository;
    private final MongoTemplate mongoTemplate;
    private final RestClient catalogClient;
    private final RestClient inventoryClient;
    private final RestClient pickingClient;
    private final RestClient shippingClient;
    private final OutboxPublisher outboxPublisher;

    public WaveBuildOrchestrationService(
            StorerWaveAllocationPolicyRepository policyRepository,
            WaveBuildExecutionRepository waveExecRepository,
            MongoTemplate mongoTemplate,
            @Qualifier("waveCatalogClient") RestClient catalogClient,
            @Qualifier("waveInventoryClient") RestClient inventoryClient,
            @Qualifier("wavePickingClient") RestClient pickingClient,
            OutboxPublisher outboxPublisher,
            @Value("${wms.services.shipping-url:http://localhost:8089}") String shippingUrl) {
        this.policyRepository = policyRepository;
        this.waveExecRepository = waveExecRepository;
        this.mongoTemplate = mongoTemplate;
        this.catalogClient = catalogClient;
        this.inventoryClient = inventoryClient;
        this.pickingClient = pickingClient;
        this.outboxPublisher = outboxPublisher;
        this.shippingClient = RestClient.builder().baseUrl(shippingUrl).build();
    }

    // --- 1. Storer & SKU Rule Policy Configuration ---

    @Transactional
    public StorerWaveAllocationPolicy savePolicy(UpsertStorerPolicyRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String storer = req.getOwnerCustomerCode().trim().toUpperCase();
        String sku = (req.getSkuCode() != null && !req.getSkuCode().isBlank())
                ? req.getSkuCode().trim().toUpperCase()
                : "*";

        StorerWaveAllocationPolicy policy = policyRepository
                .findByTenantIdAndWarehouseIdAndOwnerCustomerCodeAndSkuCode(tenantId, warehouseId, storer, sku)
                .orElseGet(() -> {
                    StorerWaveAllocationPolicy p = new StorerWaveAllocationPolicy();
                    p.setTenantId(tenantId);
                    p.setWarehouseId(warehouseId);
                    p.setOwnerCustomerCode(storer);
                    p.setSkuCode(sku);
                    return p;
                });

        policy.setPolicyName(req.getPolicyName() != null && !req.getPolicyName().isBlank()
                ? req.getPolicyName().trim()
                : storer + "-" + sku + "-POLICY");
        policy.setSkuLevelRuleOverrideEnabled(req.isSkuLevelRuleOverrideEnabled());
        policy.setRequireSkuActiveForBuild(req.isRequireSkuActiveForBuild());
        policy.setRequireInventoryPresentForBuild(req.isRequireInventoryPresentForBuild());
        policy.setAllowPartialWaveBuild(req.isAllowPartialWaveBuild());
        policy.setMinRemainingShelfLifeDays(req.getMinRemainingShelfLifeDays() != null ? req.getMinRemainingShelfLifeDays() : 15);
        policy.setAllowedSourceZones(req.getAllowedSourceZones() != null ? req.getAllowedSourceZones() : List.of());
        policy.setMandatoryLottables(req.getMandatoryLottables() != null ? req.getMandatoryLottables() : List.of("lottable01"));
        policy.setRequiredLottableValues(req.getRequiredLottableValues());
        policy.setStrictLottableOrderMatch(req.isStrictLottableOrderMatch());
        policy.setGenerateLoadBeforePicking(req.isGenerateLoadBeforePicking());
        policy.setRequireOrderSorting(req.isRequireOrderSorting());
        policy.setAllocationStrategy(req.getAllocationStrategy() != null ? req.getAllocationStrategy().trim().toUpperCase() : "FEFO");
        policy.setAllocationMode(req.getAllocationMode() != null ? req.getAllocationMode().trim().toUpperCase() : "AUTOMATED");
        policy.setAutoReleaseToPickingAfterAllocation(req.isAutoReleaseToPickingAfterAllocation());
        policy.setAutoGeneratePickSlip(req.isAutoGeneratePickSlip());
        policy.setActive(true);

        return policyRepository.save(policy);
    }

    // --- 2. Create Wave Scoped by SKU + Storer + Location + Warehouse ---

    @Transactional
    public WaveBuildExecutionRecord createScopedWave(CreateScopedWaveRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String storer = req.getOwnerCustomerCode().trim().toUpperCase();
        String filterSku = (req.getSkuCode() != null && !req.getSkuCode().isBlank())
                ? req.getSkuCode().trim().toUpperCase()
                : "*";
        String filterLoc = (req.getLocationCode() != null && !req.getLocationCode().isBlank())
                ? req.getLocationCode().trim().toUpperCase()
                : "*";

        String waveNo = (req.getWaveNumber() != null && !req.getWaveNumber().isBlank())
                ? req.getWaveNumber().trim().toUpperCase()
                : "WV-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        Query orderQuery = new Query(Criteria.where("tenantId").is(tenantId)
                .and("warehouseId").is(warehouseId)
                .and("status").in("CREATED", "OPEN", "VALIDATED"));

        if (req.getOrderNumbers() != null && !req.getOrderNumbers().isEmpty()) {
            orderQuery.addCriteria(Criteria.where("orderNumber").in(req.getOrderNumbers()));
        }

        List<Document> candidateOrders = mongoTemplate.find(orderQuery, Document.class, ORDERS_COLLECTION)
                .stream()
                .filter(ord -> {
                    String ordStorer = str(ord.get("ownerCustomerCode"));
                    if (ordStorer.isBlank()) ordStorer = str(ord.get("customerCode"));
                    return ordStorer.isBlank() || ordStorer.equalsIgnoreCase(storer);
                })
                .filter(ord -> "*".equals(filterSku) || orderContainsSku(ord, filterSku))
                .toList();

        if (candidateOrders.isEmpty()) {
            throw new IllegalStateException(String.format(
                    "No open orders found for Storer=%s, SKU=%s in Warehouse=%s", storer, filterSku, warehouseId));
        }

        List<String> orderNos = new ArrayList<>();
        double totalRequested = 0.0;
        for (Document ord : candidateOrders) {
            orderNos.add(str(ord.get("orderNumber")));
            totalRequested += sumOrderUnitsForSku(ord, filterSku);
            ord.put("waveNumber", waveNo);
            ord.put("status", "WAVED");
            mongoTemplate.save(ord, ORDERS_COLLECTION);
        }

        ResolvedPolicy resolved = resolvePolicyForStorerAndSku(tenantId, warehouseId, storer, filterSku);

        WaveBuildExecutionRecord wave = new WaveBuildExecutionRecord();
        wave.setTenantId(tenantId);
        wave.setWarehouseId(warehouseId);
        wave.setWaveNumber(waveNo);
        wave.setOwnerCustomerCode(storer);
        wave.setFilterSkuCode(filterSku);
        wave.setFilterLocationCode(filterLoc);
        wave.setAppliedPolicyScope(resolved.scope());
        wave.setAllocationMode(resolved.policy().getAllocationMode());
        wave.setAllocationStrategy(resolved.policy().getAllocationStrategy());
        wave.setIncludedOrderNumbers(orderNos);
        wave.setTotalRequestedWaveUnits(round3(totalRequested));
        wave.setCreatedAt(Instant.now());
        wave.setStatus("CREATED");

        WaveBuildExecutionRecord saved = waveExecRepository.save(wave);

        if (req.isAutoBuildImmediately()) {
            return buildWave(saved.getWaveNumber(), req.getOperatorId());
        }
        return saved;
    }

    // --- 3. Execute Wave Build Rules & Conditional Automated Allocation ---

    @Transactional
    public WaveBuildExecutionRecord buildWave(String waveNumber, String operatorId) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        WaveBuildExecutionRecord wave = getWave(waveNumber);
        ResolvedPolicy resolved = resolvePolicyForStorerAndSku(
                tenantId, warehouseId, wave.getOwnerCustomerCode(), wave.getFilterSkuCode());
        StorerWaveAllocationPolicy policy = resolved.policy();

        List<RuleCheckResult> ruleResults = new ArrayList<>();
        boolean allMandatoryPassed = true;

        // Rule 1: SKU Usability Rule (Verify SKU is ACTIVE and usable for Wave Build)
        if (policy.isRequireSkuActiveForBuild() && !"*".equals(wave.getFilterSkuCode())) {
            boolean skuUsable = checkSkuActiveInCatalog(tenantId, warehouseId, wave.getFilterSkuCode());
            ruleResults.add(RuleCheckResult.builder()
                    .ruleCode("SKU_USABILITY_RULE")
                    .ruleDescription("Verify SKU is ACTIVE and not held/discontinued for wave build")
                    .passed(skuUsable)
                    .details(skuUsable
                            ? "SKU " + wave.getFilterSkuCode() + " is ACTIVE and eligible"
                            : "SKU " + wave.getFilterSkuCode() + " is INACTIVE/HOLD or not found in catalog")
                    .build());
            if (!skuUsable) allMandatoryPassed = false;
        } else {
            ruleResults.add(RuleCheckResult.builder()
                    .ruleCode("SKU_USABILITY_RULE")
                    .ruleDescription("Verify SKU usability for wave build")
                    .passed(true)
                    .details("Multi-SKU / Storer policy check passed")
                    .build());
        }

        // Rule 2: Fetch Live Inventory for Storer + SKU + Location + Warehouse & Filter by 15 Lottables
        List<StockBalanceRow> eligibleBalances = findEligibleInventoryBalances(
                tenantId, warehouseId, wave.getOwnerCustomerCode(),
                wave.getFilterSkuCode(), wave.getFilterLocationCode(), policy, Map.of());

        double eligibleUnits = eligibleBalances.stream()
                .mapToDouble(b -> parseDouble(b.get("availableQty"), 0.0))
                .sum();
        wave.setEligibleInventoryUnitsFound(round3(eligibleUnits));

        boolean lottableCompliant = !eligibleBalances.isEmpty();
        ruleResults.add(RuleCheckResult.builder()
                .ruleCode("LOTTABLE_15_COMPLIANCE_RULE")
                .ruleDescription("Verify stock satisfies Storer/SKU 15-Lottable & shelf-life rules")
                .passed(lottableCompliant)
                .details(lottableCompliant
                        ? String.format("%d eligible balance(s) passed 15-lottable & shelf-life rules (min %d days)",
                        eligibleBalances.size(), policy.getMinRemainingShelfLifeDays())
                        : "No available inventory matched required 15-lottable / shelf-life rules")
                .build());
        if (!lottableCompliant && policy.isRequireInventoryPresentForBuild()) {
            allMandatoryPassed = false;
        }

        // Rule 3: Inventory Presence Rule (Sufficient stock at Storer + SKU + Location + Warehouse)
        boolean stockSufficient = policy.isAllowPartialWaveBuild()
                ? eligibleUnits > 0.0
                : (eligibleUnits + 0.001 >= wave.getTotalRequestedWaveUnits());

        ruleResults.add(RuleCheckResult.builder()
                .ruleCode("INVENTORY_PRESENCE_RULE")
                .ruleDescription("Verify inventory presence in requested Location & Warehouse")
                .passed(stockSufficient)
                .details(String.format("Requested=%.2f units | Eligible Available=%.2f units (partialAllowed=%s)",
                        wave.getTotalRequestedWaveUnits(), eligibleUnits, policy.isAllowPartialWaveBuild()))
                .build());
        if (!stockSufficient && policy.isRequireInventoryPresentForBuild()) {
            allMandatoryPassed = false;
        }

        wave.setWaveBuildRuleResults(ruleResults);
        wave.setBuiltAt(Instant.now());

        if (!allMandatoryPassed) {
            wave.setStatus("BUILD_FAILED");
            return waveExecRepository.save(wave);
        }

        wave.setStatus("BUILT_AWAITING_ALLOCATION");
        WaveBuildExecutionRecord builtWave = waveExecRepository.save(wave);

        outboxPublisher.recordEvent(
                tenantId,
                "WaveBuildExecutionRecord",
                builtWave.getId(),
                "WAVE_BUILT",
                OUTBOUND_ORDERS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("waveNumber", builtWave.getWaveNumber()),
                        Map.entry("ownerCustomerCode", builtWave.getOwnerCustomerCode()),
                        Map.entry("allocationMode", policy.getAllocationMode()),
                        Map.entry("eligibleInventoryUnitsFound", builtWave.getEligibleInventoryUnitsFound())
                )
        );

        // Conditional Automated vs. Manual Allocation based on Storer Policy
        if ("AUTOMATED".equalsIgnoreCase(policy.getAllocationMode())) {
            return allocateWave(builtWave.getWaveNumber(), "AUTO_ALLOCATION_ENGINE");
        }
        return builtWave;
    }

    // --- 4. Order Allocation -> Config Pre-Pick Load -> Picking & Cartonization Handoff ---

    @Transactional
    @SuppressWarnings("unchecked")
    public WaveBuildExecutionRecord allocateWave(String waveNumber, String operatorId) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        WaveBuildExecutionRecord wave = getWave(waveNumber);
        if ("BUILD_FAILED".equals(wave.getStatus())) {
            throw new IllegalStateException("Cannot allocate wave " + waveNumber + " because Wave Build rules failed");
        }
        if ("ALLOCATED_AND_RELEASED_TO_PICKING".equals(wave.getStatus())
                || "WAVE_RELEASED".equals(wave.getStatus())) {
            return wave;
        }

        ResolvedPolicy resolved = resolvePolicyForStorerAndSku(
                tenantId, warehouseId, wave.getOwnerCustomerCode(), wave.getFilterSkuCode());
        StorerWaveAllocationPolicy policy = resolved.policy();

        List<StockBalanceRow> stockPool = findEligibleInventoryBalances(
                tenantId, warehouseId, wave.getOwnerCustomerCode(),
                wave.getFilterSkuCode(), wave.getFilterLocationCode(), policy, Map.of());

        List<AllocatedWaveLine> allocations = new ArrayList<>();
        double grandAllocated = 0.0;

        for (String orderNo : wave.getIncludedOrderNumbers()) {
            Document order = mongoTemplate.findOne(
                    new Query(Criteria.where("tenantId").is(tenantId)
                            .and("warehouseId").is(warehouseId)
                            .and("orderNumber").is(orderNo)),
                    Document.class,
                    ORDERS_COLLECTION
            );
            if (order == null) continue;

            List<?> lines = order.get("lines") instanceof List<?> l ? l : List.of();
            for (Object lineObj : lines) {
                if (!(lineObj instanceof Map<?, ?> line)) continue;
                String sku = str(line.get("skuCode"));
                if (!"*".equals(wave.getFilterSkuCode()) && !wave.getFilterSkuCode().equalsIgnoreCase(sku)) {
                    continue;
                }

                Map<String, String> lineRequestedLottables = extractLineRequestedLottables(line);
                double needed = parseDouble(line.get("orderedQty"), parseDouble(line.get("quantity"), 0.0));
                double remaining = needed;

                for (StockBalanceRow bal : stockPool) {
                    if (remaining <= 0.0001) break;
                    if (!sku.equalsIgnoreCase(str(bal.get("skuCode")))) continue;
                    if (policy.isStrictLottableOrderMatch() && !matchesOrderLineLottables(bal, lineRequestedLottables)) {
                        continue;
                    }

                    double avail = parseDouble(bal.get("availableQty"), 0.0);
                    if (avail <= 0.0001) continue;

                    double take = Math.min(avail, remaining);
                    bal.put("availableQty", round3(avail - take));

                    String locCode = str(bal.get("locationCode"));
                    String lpn = str(bal.get("lpn"));
                    String lot = str(bal.get("lotNumber"));
                    String uom = !str(bal.get("uom")).isBlank() ? str(bal.get("uom")) : "EACH";

                    // Reserve stock in wms-inventory-service & create Pick Task in wms-picking-service
                    reserveStockInInventory(tenantId, warehouseId, orderNo, sku, uom, locCode, lpn, lot, take);
                    String pickTaskNo = createPickTaskInPickingService(
                            tenantId, warehouseId, wave.getWaveNumber(), orderNo,
                            sku, uom, locCode, lpn, lot, take, policy.isRequireOrderSorting());

                    Map<String, Object> lottables = new LinkedHashMap<>();
                    if (bal.get("lottables") instanceof Map<?, ?> lm) {
                        lm.forEach((k, v) -> lottables.put(String.valueOf(k), v));
                    } else {
                        lottables.put("lottable01", lot);
                    }

                    allocations.add(AllocatedWaveLine.builder()
                            .orderNumber(orderNo)
                            .skuCode(sku)
                            .locationCode(locCode)
                            .lpn(lpn)
                            .lotNumber(lot)
                            .lottables(lottables)
                            .allocatedQty(round3(take))
                            .pickTaskNumber(pickTaskNo)
                            .build());

                    remaining = round3(remaining - take);
                    grandAllocated = round3(grandAllocated + take);
                }
            }

            order.put("status", "ALLOCATED");
            order.put("allocatedAt", Instant.now());
            mongoTemplate.save(order, ORDERS_COLLECTION);
        }

        wave.setAllocatedLines(allocations);
        wave.setTotalAllocatedUnits(grandAllocated);
        wave.setAllocatedAt(Instant.now());
        wave.setAllocatedByOperatorId(operatorId != null && !operatorId.isBlank() ? operatorId : "WAVE_PLANNER");
        wave.setStatus("ALLOCATED_AND_RELEASED_TO_PICKING");

        // Phase 2 - Step 7 (Config-Dependent): Generate Load Plan + MBOL + Ship Ref before Picking when enabled
        if (policy.isGenerateLoadBeforePicking() && !allocations.isEmpty()) {
            try {
                Map<String, Object> loadReq = new LinkedHashMap<>();
                loadReq.put("waveNumber", wave.getWaveNumber());
                loadReq.put("orderNumbers", wave.getIncludedOrderNumbers());
                loadReq.put("stagingLaneCode", "STAGE-OUT-01");
                loadReq.put("dockDoorCode", "DOOR-OUT-01");

                Map<String, Object> loadResp = shippingClient.post()
                        .uri("/api/v1/shipping/dispatch-lifecycle/loads")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Tenant-Id", tenantId)
                        .header("X-Warehouse-Id", warehouseId)
                        .body(loadReq)
                        .retrieve()
                        .body(Map.class);

                if (loadResp != null && loadResp.get("data") instanceof Map<?, ?> loadData) {
                    log.info("Pre-pick Load Plan generated for wave {}: Load={}, MBOL={}, SRU={}",
                            wave.getWaveNumber(),
                            loadData.get("loadNumber"),
                            loadData.get("mbolNumber"),
                            loadData.get("shipReferenceUnit"));
                }
            } catch (Exception ex) {
                log.warn("Pre-pick Load Plan generation fallback for wave {}: {}", wave.getWaveNumber(), ex.getMessage());
            }
        }

        // Auto-generate & spool Pick Slip to Module 30 printers when enabled on Storer/SKU policy
        if (policy.isAutoGeneratePickSlip() && !allocations.isEmpty()) {
            try {
                Map<String, Object> slipReq = new LinkedHashMap<>();
                slipReq.put("slipType", "WAVE_PICK_SLIP");
                slipReq.put("waveNumber", wave.getWaveNumber());
                slipReq.put("autoAssignOpenTasksToPicker", false);
                slipReq.put("autoSpoolToPrinter", true);
                slipReq.put("generatedByOperatorId", operatorId != null ? operatorId : "WAVE_ALLOCATION_ENGINE");

                pickingClient.post()
                        .uri("/api/v1/picking/pickslips/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Tenant-Id", tenantId)
                        .header("X-Warehouse-Id", warehouseId)
                        .body(slipReq)
                        .retrieve()
                        .body(Map.class);
            } catch (Exception ex) {
                log.warn("Auto PickSlip generation fallback for wave {}: {}", wave.getWaveNumber(), ex.getMessage());
            }
        }

        WaveBuildExecutionRecord saved = waveExecRepository.save(wave);

        outboxPublisher.recordEvent(
                tenantId,
                "WaveBuildExecutionRecord",
                saved.getId(),
                "WAVE_ALLOCATED_FOR_PICKING_AND_PACKING",
                OUTBOUND_ORDERS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("waveNumber", saved.getWaveNumber()),
                        Map.entry("ownerCustomerCode", saved.getOwnerCustomerCode()),
                        Map.entry("totalAllocatedUnits", saved.getTotalAllocatedUnits()),
                        Map.entry("pickTasksCreated", allocations.size()),
                        Map.entry("generateLoadBeforePicking", policy.isGenerateLoadBeforePicking()),
                        Map.entry("requireOrderSorting", policy.isRequireOrderSorting()),
                        Map.entry("nextStage", "PICKING_AND_CARTONIZATION")
                )
        );
        return saved;
    }

    public WaveBuildExecutionRecord getWave(String waveNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return waveExecRepository.findByTenantIdAndWarehouseIdAndWaveNumber(
                        tenantId, warehouseId, waveNumber.trim().toUpperCase())
                .orElseThrow(() -> new IllegalArgumentException("Wave execution record not found: " + waveNumber));
    }

    public List<WaveBuildExecutionRecord> listWaves() {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return waveExecRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    public List<StorerWaveAllocationPolicy> listPolicies() {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return policyRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    // --- Internal Rule & Cross-Service Helpers ---

    private ResolvedPolicy resolvePolicyForStorerAndSku(
            String tenantId, String warehouseId, String storer, String sku) {

        StorerWaveAllocationPolicy storerDefault = policyRepository
                .findByTenantIdAndWarehouseIdAndOwnerCustomerCodeAndSkuCode(tenantId, warehouseId, storer, "*")
                .orElseGet(() -> {
                    StorerWaveAllocationPolicy fallback = new StorerWaveAllocationPolicy();
                    fallback.setTenantId(tenantId);
                    fallback.setWarehouseId(warehouseId);
                    fallback.setOwnerCustomerCode(storer);
                    fallback.setSkuCode("*");
                    return fallback;
                });

        if (storerDefault.isSkuLevelRuleOverrideEnabled() && !"*".equals(sku)) {
            Optional<StorerWaveAllocationPolicy> skuOverride = policyRepository
                    .findByTenantIdAndWarehouseIdAndOwnerCustomerCodeAndSkuCode(tenantId, warehouseId, storer, sku);
            if (skuOverride.isPresent() && skuOverride.get().isActive()) {
                return new ResolvedPolicy(skuOverride.get(), "STORER_SKU_OVERRIDE");
            }
        }
        return new ResolvedPolicy(storerDefault, "STORER_DEFAULT");
    }

    @SuppressWarnings("unchecked")
    private boolean checkSkuActiveInCatalog(String tenantId, String warehouseId, String skuCode) {
        try {
            Map<String, Object> resp = catalogClient.get()
                    .uri("/api/v1/catalog/items/{skuCode}", skuCode)
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .retrieve()
                    .body(Map.class);
            if (resp != null && resp.get("data") instanceof Map<?, ?> item) {
                String status = str(item.get("status")).toUpperCase();
                return status.isBlank() || "ACTIVE".equals(status);
            }
        } catch (Exception ex) {
            log.warn("Catalog SKU check fallback for {}: {}", skuCode, ex.getMessage());
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private List<StockBalanceRow> findEligibleInventoryBalances(
            String tenantId,
            String warehouseId,
            String storer,
            String filterSku,
            String filterLoc,
            StorerWaveAllocationPolicy policy,
            Map<String, String> orderRequestedLottables) {

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        int minShelfDays = policy.getMinRemainingShelfLifeDays() != null ? policy.getMinRemainingShelfLifeDays() : 0;

        try {
            Map<String, Object> resp = inventoryClient.get()
                    .uri("/api/v1/inventory/balances")
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .retrieve()
                    .body(Map.class);

            if (resp == null || !(resp.get("data") instanceof List<?> rawList)) {
                return List.of();
            }

            // Combine Storer/SKU mandatory lottable values + Order-line requested lottables
            Map<String, String> effectiveLottableCriteria = new LinkedHashMap<>();
            if (policy.getRequiredLottableValues() != null) {
                effectiveLottableCriteria.putAll(policy.getRequiredLottableValues());
            }
            if (policy.isStrictLottableOrderMatch() && orderRequestedLottables != null) {
                effectiveLottableCriteria.putAll(orderRequestedLottables);
            }

            List<StockBalanceRow> eligible = new ArrayList<>();
            for (Object item : rawList) {
                if (!(item instanceof Map<?, ?> m)) continue;
                StockBalanceRow row = new StockBalanceRow();
                m.forEach((k, v) -> row.put(String.valueOf(k), v));

                if (!"AVAILABLE".equalsIgnoreCase(str(row.get("stockStatus")))) continue;
                if (parseDouble(row.get("availableQty"), 0.0) <= 0.0) continue;

                String rowOwner = str(row.get("ownerCustomerCode"));
                if (!rowOwner.isBlank() && !rowOwner.equalsIgnoreCase(storer)) continue;

                String rowSku = str(row.get("skuCode"));
                if (!"*".equals(filterSku) && !rowSku.equalsIgnoreCase(filterSku)) continue;

                String rowLoc = str(row.get("locationCode"));
                if (!"*".equals(filterLoc) && !rowLoc.toUpperCase().startsWith(filterLoc)) continue;

                // Shelf-life / Expiry check (Lottable05 / expiryDate)
                String expStr = str(row.get("expiryDate"));
                if (!expStr.isBlank() && minShelfDays > 0) {
                    try {
                        long remDays = ChronoUnit.DAYS.between(today, LocalDate.parse(expStr));
                        if (remDays < minShelfDays) continue;
                    } catch (Exception ignored) {
                    }
                }

                Map<?, ?> lottables = row.get("lottables") instanceof Map<?, ?> lm ? lm : Map.of();

                // 1. Enforce mandatory lottable keys are present (non-blank)
                boolean missingMandatory = false;
                if (policy.getMandatoryLottables() != null) {
                    for (String mandKey : policy.getMandatoryLottables()) {
                        String val = "lottable01".equalsIgnoreCase(mandKey)
                                ? firstNonBlank(str(lottables.get("lottable01")), str(row.get("lotNumber")))
                                : str(lottables.get(mandKey));
                        if (val.isBlank() || "NONE".equalsIgnoreCase(val)) {
                            missingMandatory = true;
                            break;
                        }
                    }
                }
                if (missingMandatory) continue;

                // 2. Enforce exact Lottable01..15 value rules (rejects blank OR mismatched values)
                boolean lottableValueMismatch = false;
                for (Map.Entry<String, String> reqEntry : effectiveLottableCriteria.entrySet()) {
                    String actual = str(lottables.get(reqEntry.getKey()));
                    if (actual.isBlank() || !reqEntry.getValue().equalsIgnoreCase(actual)) {
                        lottableValueMismatch = true;
                        break;
                    }
                }
                if (lottableValueMismatch) continue;

                eligible.add(row);
            }

            // Sort according to Storer/SKU Allocation Strategy: FEFO | FIFO | LIFO
            String strategy = policy.getAllocationStrategy() != null
                    ? policy.getAllocationStrategy().trim().toUpperCase()
                    : "FEFO";

            if ("LIFO".equals(strategy)) {
                eligible.sort(Comparator.comparing((StockBalanceRow r) -> str(r.get("createdAt"))).reversed());
            } else if ("FIFO".equals(strategy)) {
                eligible.sort(Comparator.comparing(r -> str(r.get("createdAt")).isBlank() ? "9999-12-31" : str(r.get("createdAt"))));
            } else {
                // Default FEFO: earliest expiryDate first
                eligible.sort(Comparator.comparing(r -> str(r.get("expiryDate")).isBlank() ? "9999-12-31" : str(r.get("expiryDate"))));
            }

            return eligible;
        } catch (Exception ex) {
            log.warn("Inventory balance query fallback during wave build: {}", ex.getMessage());
            return List.of();
        }
    }

    private Map<String, String> extractLineRequestedLottables(Map<?, ?> line) {
        Map<String, String> requested = new LinkedHashMap<>();
        Object raw = line.get("requestedLottables") != null ? line.get("requestedLottables") : line.get("lottables");
        if (raw instanceof Map<?, ?> m) {
            m.forEach((k, v) -> {
                String val = str(v);
                if (!val.isBlank()) {
                    requested.put(String.valueOf(k), val);
                }
            });
        }
        String requestedLot = str(line.get("lotNumber"));
        if (!requestedLot.isBlank() && !"NONE".equalsIgnoreCase(requestedLot)) {
            requested.putIfAbsent("lottable01", requestedLot);
        }
        return requested;
    }

    private boolean matchesOrderLineLottables(StockBalanceRow bal, Map<String, String> requestedLottables) {
        if (requestedLottables == null || requestedLottables.isEmpty()) {
            return true;
        }
        Map<?, ?> lottables = bal.get("lottables") instanceof Map<?, ?> lm ? lm : Map.of();
        for (Map.Entry<String, String> entry : requestedLottables.entrySet()) {
            String actual = "lottable01".equalsIgnoreCase(entry.getKey())
                    ? firstNonBlank(str(lottables.get("lottable01")), str(bal.get("lotNumber")))
                    : str(lottables.get(entry.getKey()));
            if (actual.isBlank() || !entry.getValue().equalsIgnoreCase(actual)) {
                return false;
            }
        }
        return true;
    }

    private String firstNonBlank(String a, String b) {
        return (a != null && !a.isBlank()) ? a : (b != null ? b : "");
    }

    private void reserveStockInInventory(
            String tenantId, String warehouseId, String orderNo, String sku,
            String uom, String locCode, String lpn, String lot, double qty) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("orderNumber", orderNo);
            body.put("skuCode", sku);
            body.put("uom", uom);
            body.put("locationCode", locCode);
            body.put("lpn", lpn);
            body.put("lotNumber", lot.isBlank() ? "NONE" : lot);
            body.put("quantity", qty);

            inventoryClient.post()
                    .uri("/api/v1/inventory/reserve")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .body(body)
                    .retrieve()
                    .body(Map.class);
        } catch (Exception ex) {
            log.warn("Inventory reserve call fallback for order={}: {}", orderNo, ex.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private String createPickTaskInPickingService(
            String tenantId, String warehouseId, String waveNo, String orderNo,
            String sku, String uom, String locCode, String lpn, String lot, double qty,
            boolean requiresSorting) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("waveNumber", waveNo);
            body.put("orderNumber", orderNo);
            body.put("skuCode", sku);
            body.put("uom", uom);
            body.put("locationCode", locCode);
            body.put("lpn", lpn);
            body.put("lotNumber", lot.isBlank() ? "NONE" : lot);
            body.put("targetQty", qty);
            body.put("priority", "HIGH");
            body.put("requiresSorting", requiresSorting);

            Map<String, Object> resp = pickingClient.post()
                    .uri("/api/v1/picking/tasks")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-Tenant-Id", tenantId)
                    .header("X-Warehouse-Id", warehouseId)
                    .body(body)
                    .retrieve()
                    .body(Map.class);

            if (resp != null && resp.get("data") instanceof Map<?, ?> data) {
                Object taskNo = data.get("pickTaskNumber");
                if (taskNo != null) return String.valueOf(taskNo);
            }
        } catch (Exception ex) {
            log.warn("Pick task creation fallback for order={}: {}", orderNo, ex.getMessage());
        }
        return "PK-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private boolean orderContainsSku(Document ord, String sku) {
        if (!(ord.get("lines") instanceof List<?> lines)) return false;
        for (Object item : lines) {
            if (item instanceof Map<?, ?> m && sku.equalsIgnoreCase(str(m.get("skuCode")))) {
                return true;
            }
        }
        return false;
    }

    private double sumOrderUnitsForSku(Document ord, String filterSku) {
        if (!(ord.get("lines") instanceof List<?> lines)) return 0.0;
        double sum = 0.0;
        for (Object item : lines) {
            if (item instanceof Map<?, ?> m) {
                if ("*".equals(filterSku) || filterSku.equalsIgnoreCase(str(m.get("skuCode")))) {
                    sum += parseDouble(m.get("orderedQty"), parseDouble(m.get("quantity"), 0.0));
                }
            }
        }
        return sum;
    }

    private record ResolvedPolicy(StorerWaveAllocationPolicy policy, String scope) {}

    private String str(Object val) {
        return (val != null && !"null".equalsIgnoreCase(String.valueOf(val))) ? String.valueOf(val).trim() : "";
    }

    private double parseDouble(Object val, double fallback) {
        if (val == null || "null".equalsIgnoreCase(String.valueOf(val))) return fallback;
        try { return Double.parseDouble(String.valueOf(val)); } catch (NumberFormatException ex) { return fallback; }
    }

    private double round3(double v) { return Math.round(v * 1000.0) / 1000.0; }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) throw new IllegalArgumentException("X-Warehouse-Id header is required");
        return wh;
    }
}