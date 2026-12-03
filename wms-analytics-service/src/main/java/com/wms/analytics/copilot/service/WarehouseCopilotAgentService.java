package com.wms.analytics.copilot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.analytics.copilot.dto.CopilotActionProposal;
import com.wms.analytics.copilot.dto.CopilotChatRequest;
import com.wms.analytics.copilot.dto.CopilotChatResponse;
import com.wms.common.tenant.TenantContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
public class WarehouseCopilotAgentService {

    private static final Pattern WAVE_PATTERN = Pattern.compile("\\b(WV-[A-Z0-9-]+)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern SKU_PATTERN = Pattern.compile("\\b(FAB-[A-Z0-9-]+|SKU-[A-Z0-9-]+)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern ZONE_PATTERN = Pattern.compile("\\b(Z-[A-Z0-9-]+|DOCK-[A-Z0-9-]+)\\b", Pattern.CASE_INSENSITIVE);

    private final WarehouseCopilotToolsService toolsService;
    private final ObjectMapper objectMapper;
    private final RestClient llmClient;
    private final boolean llmEnabled;
    private final String apiKey;
    private final String model;

    public WarehouseCopilotAgentService(
            WarehouseCopilotToolsService toolsService,
            ObjectMapper objectMapper,
            @Value("${wms.copilot.llm.enabled:true}") boolean llmEnabled,
            @Value("${wms.copilot.llm.base-url:https://generativelanguage.googleapis.com/v1beta/openai}") String baseUrl,
            @Value("${wms.copilot.llm.api-key:}") String apiKey,
            @Value("${wms.copilot.llm.model:gemini-2.5-flash}") String model) {
        this.toolsService = toolsService;
        this.objectMapper = objectMapper;
        this.llmEnabled = llmEnabled;
        this.apiKey = apiKey != null ? apiKey.trim() : "";
        this.model = model;
        this.llmClient = RestClient.builder().baseUrl(baseUrl).build();
    }

    public CopilotChatResponse chat(CopilotChatRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        String sessionId = (req.getSessionId() != null && !req.getSessionId().isBlank())
                ? req.getSessionId().trim()
                : "COP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        if (llmEnabled && !apiKey.isBlank()) {
            try {
                return runLlmAgentLoop(tenantId, warehouseId, sessionId, req);
            } catch (Exception ex) {
                log.warn("LLM Copilot loop fell back to deterministic intent engine: {}", ex.getMessage());
            }
        }
        return runDeterministicIntentEngine(tenantId, warehouseId, sessionId, req.getMessage());
    }

    @SuppressWarnings("unchecked")
    private CopilotChatResponse runLlmAgentLoop(
            String tenantId, String warehouseId, String sessionId, CopilotChatRequest req) throws Exception {

        List<String> toolsInvoked = new ArrayList<>();
        List<CopilotActionProposal> proposals = new ArrayList<>();
        Map<String, Object> lastSnapshot = new LinkedHashMap<>();

        List messages = new ArrayList<>();
        messages.add(Map.<String, Object>of(
                "role", "system",
                "content", "You are the WMS Supervisor Copilot for Tenant " + tenantId + " in Warehouse " + warehouseId +
                        ". Always call the provided warehouse tools to inspect live wave rules, 15-lottable inventory, " +
                        "Module 30 print spool jobs, or suggested putaway locations before answering. Be concise and factual."
        ));

        if (req.getHistory() != null) {
            for (CopilotChatRequest.ChatTurn turn : req.getHistory()) {
                if (turn.getRole() != null && turn.getContent() != null) {
                    messages.add(Map.<String, Object>of("role", turn.getRole(), "content", turn.getContent()));
                }
            }
        }
        messages.add(Map.<String, Object>of("role", "user", "content", req.getMessage()));

        List toolSpecs = buildOpenAiToolSchemas();

        for (int turn = 0; turn < 4; turn++) {
            Map<String, Object> llmBody = new LinkedHashMap<>();
            llmBody.put("model", model);
            llmBody.put("messages", messages);
            llmBody.put("tools", toolSpecs);
            llmBody.put("tool_choice", "auto");

            Map<String, Object> completion = llmClient.post()
                    .uri("/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("Authorization", "Bearer " + apiKey)
                    .body(llmBody)
                    .retrieve()
                    .body(Map.class);

            if (completion == null || !(completion.get("choices") instanceof List<?> choices) || choices.isEmpty()) {
                break;
            }
            Map<?, ?> firstChoice = (Map<?, ?>) choices.get(0);
            Map<?, ?> assistantMsg = (Map<?, ?>) firstChoice.get("message");
            if (assistantMsg == null) break;

            if (assistantMsg.get("tool_calls") instanceof List<?> toolCalls && !toolCalls.isEmpty()) {
                Map<String, Object> assistantRecord = new LinkedHashMap<>();
                assistantRecord.put("role", "assistant");
                assistantRecord.put("content", assistantMsg.get("content"));
                assistantRecord.put("tool_calls", toolCalls);
                messages.add(assistantRecord);

                for (Object tcObj : toolCalls) {
                    if (!(tcObj instanceof Map<?, ?> tc)) continue;
                    String toolCallId = String.valueOf(tc.get("id"));
                    Map<?, ?> fn = (Map<?, ?>) tc.get("function");
                    String fnName = String.valueOf(fn.get("name"));

                    Object rawArgs = fn.get("arguments");
                    Map<String, Object> args = (rawArgs instanceof Map<?, ?>)
                            ? objectMapper.convertValue(rawArgs, Map.class)
                            : objectMapper.readValue(rawArgs != null ? String.valueOf(rawArgs) : "{}", Map.class);

                    toolsInvoked.add(fnName);
                    Map<String, Object> toolResult = dispatchTool(tenantId, warehouseId, fnName, args, proposals);
                    lastSnapshot.put(fnName, toolResult);

                    messages.add(Map.<String, Object>of(
                            "role", "tool",
                            "tool_call_id", toolCallId,
                            "content", objectMapper.writeValueAsString(toolResult)
                    ));
                }
                continue;
            }

            String finalReply = assistantMsg.get("content") != null
                    ? String.valueOf(assistantMsg.get("content"))
                    : "Completed warehouse inspection.";

            return CopilotChatResponse.builder()
                    .sessionId(sessionId)
                    .reply(finalReply)
                    .reasoningMode("LLM_TOOL_CALLING")
                    .toolsInvoked(toolsInvoked)
                    .proposedActions(proposals)
                    .structuredSnapshot(lastSnapshot)
                    .respondedAt(Instant.now())
                    .build();
        }

        return runDeterministicIntentEngine(tenantId, warehouseId, sessionId, req.getMessage());
    }

    private CopilotChatResponse runDeterministicIntentEngine(
            String tenantId, String warehouseId, String sessionId, String rawMessage) {

        String msg = rawMessage.trim();
        String lower = msg.toLowerCase();
        List<String> toolsInvoked = new ArrayList<>();
        List<CopilotActionProposal> proposals = new ArrayList<>();
        Map<String, Object> snapshot = new LinkedHashMap<>();

        String waveNo = extractMatch(WAVE_PATTERN, msg);
        String skuCode = extractMatch(SKU_PATTERN, msg);
        String zoneLoc = extractMatch(ZONE_PATTERN, msg);

        // Intent 1: Putaway / Suggested Location Recommendation
        if (lower.contains("putaway") || lower.contains("where should") || lower.contains("suggest") || lower.contains("bin")) {
            String targetSku = !skuCode.isBlank() ? skuCode : "FAB-SJ-180GSM-GRG";
            String itemType = lower.contains("cold") ? "COLD_CHAIN" : (lower.contains("roll") || lower.contains("fabric") ? "TEXTILE_ROLL" : "AMBIENT");
            toolsInvoked.add("recommend_putaway_location");
            Map<String, Object> rec = toolsService.recommendPutawayLocation(tenantId, warehouseId, targetSku, itemType, 10.0, 18.5, 0.08);
            snapshot.put("recommend_putaway_location", rec);

            String reply;
            if (rec.get("primaryRecommendedLocation") instanceof Map<?, ?> primary) {
                reply = String.format(
                        "Suggested Location Engine recommends **%s** (Zone `%s`, Match Score **%s/100**) for SKU `%s` (`%s`). Rationale: %s",
                        primary.get("locationCode"),
                        primary.get("zoneCode"),
                        primary.get("matchScore"),
                        targetSku,
                        itemType,
                        primary.get("selectionReason")
                );
            } else {
                reply = "Unable to compute a suggested putaway location: " + rec.getOrDefault("error", "No eligible bins found.");
            }
            return buildResponse(sessionId, reply, toolsInvoked, proposals, snapshot);
        }

        // Intent 2: Print Spooler / Pick Slip Diagnostics
        if (lower.contains("print") || lower.contains("spool") || lower.contains("slip") || lower.contains("zebra")) {
            toolsInvoked.add("diagnose_print_spool_and_slips");
            Map<String, Object> diag = toolsService.diagnosePrintSpoolAndPickSlips(tenantId, warehouseId);
            snapshot.put("diagnose_print_spool_and_slips", diag);

            int totalJobs = (int) toolsService.parseDouble(diag.get("totalPrintJobs"), 0);
            int failedJobs = (int) toolsService.parseDouble(diag.get("failedPrintJobsCount"), 0);
            int totalSlips = (int) toolsService.parseDouble(diag.get("totalPickSlips"), 0);
            int spooledSlips = (int) toolsService.parseDouble(diag.get("spooledPickSlipsCount"), 0);

            if (failedJobs > 0 && diag.get("failedPrintJobs") instanceof List<?> failedList && !failedList.isEmpty()
                    && failedList.get(0) instanceof Map<?, ?> firstFailed) {
                String failedJobNo = String.valueOf(firstFailed.get("jobNumber"));
                proposals.add(CopilotActionProposal.builder()
                        .proposalId("PROP-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase())
                        .actionType("RETRY_PRINT_JOB")
                        .title("Retry Failed Print Job " + failedJobNo)
                        .description("Re-dispatch failed spool job " + failedJobNo + " through Module 30 PrinterSpoolerService.")
                        .riskLevel("LOW")
                        .parameters(Map.of("jobNumber", failedJobNo))
                        .build());
            }

            String reply = String.format(
                    "Module 30 Printer & Pick Slip Diagnostics for **%s**: **%d/%d** Pick Slips are `SPOOLED`, and **%d/%d** hardware print jobs are in `FAILED` state.",
                    warehouseId, spooledSlips, totalSlips, failedJobs, totalJobs
            );
            return buildResponse(sessionId, reply, toolsInvoked, proposals, snapshot);
        }

        // Intent 3: 15-Lottable Inventory / Expiring Stock / Grade Check
        if (lower.contains("inventory") || lower.contains("stock") || lower.contains("lottable")
                || lower.contains("grade") || lower.contains("expir")) {
            String grade = lower.contains("grade_a") || lower.contains("grade a") ? "GRADE_A" : null;
            Integer expDays = lower.contains("expir") ? 60 : null;
            toolsInvoked.add("query_15_lottable_inventory");

            Map<String, Object> inv = toolsService.queryLottableInventory(
                    tenantId, warehouseId, skuCode, zoneLoc, grade, expDays);
            snapshot.put("query_15_lottable_inventory", inv);

            int count = (int) toolsService.parseDouble(inv.get("matchedBalanceCount"), 0);
            double avail = toolsService.parseDouble(inv.get("totalAvailableUnits"), 0.0);
            double res = toolsService.parseDouble(inv.get("totalReservedUnits"), 0.0);

            String reply = String.format(
                    "Found **%d** matching inventory balance(s) in **%s**%s%s: **%.2f** units `AVAILABLE` and **%.2f** units `RESERVED`.",
                    count,
                    warehouseId,
                    !skuCode.isBlank() ? " for SKU `" + skuCode + "`" : "",
                    grade != null ? " with `lottable07=" + grade + "`" : "",
                    avail,
                    res
            );
            return buildResponse(sessionId, reply, toolsInvoked, proposals, snapshot);
        }

        // Default / Intent 4: Wave Build & Allocation Diagnostics
        toolsInvoked.add("inspect_wave_execution");
        Map<String, Object> waveDiag = toolsService.inspectWaveExecution(tenantId, warehouseId, waveNo);
        snapshot.put("inspect_wave_execution", waveDiag);

        if (Boolean.TRUE.equals(waveDiag.get("found")) && waveDiag.get("wave") instanceof Map<?, ?> wv) {
            String status = String.valueOf(wv.get("status"));
            String wNo = String.valueOf(wv.get("waveNumber"));
            StringBuilder sb = new StringBuilder();
            sb.append(String.format("Wave **%s** (Storer `%s`, SKU `%s`, Loc `%s`) is currently **%s** (%s/%s units allocated). ",
                    wNo, wv.get("ownerCustomerCode"), wv.get("filterSkuCode"), wv.get("filterLocationCode"),
                    status, wv.get("totalAllocatedUnits"), wv.get("totalRequestedWaveUnits")));

            if (wv.get("waveBuildRuleResults") instanceof List<?> rules) {
                for (Object rObj : rules) {
                    if (rObj instanceof Map<?, ?> r) {
                        sb.append(String.format("[%s: %s — %s] ",
                                r.get("ruleCode"), Boolean.TRUE.equals(r.get("passed")) ? "PASS" : "FAIL", r.get("details")));
                    }
                }
            }

            if ("BUILT_AWAITING_ALLOCATION".equalsIgnoreCase(status)) {
                proposals.add(CopilotActionProposal.builder()
                        .proposalId("PROP-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase())
                        .actionType("ALLOCATE_WAVE")
                        .title("Allocate & Release Wave " + wNo)
                        .description("Reserve 15-lottable stock and release pick tasks & cartonization queue for " + wNo + ".")
                        .riskLevel("MEDIUM")
                        .parameters(Map.of("waveNumber", wNo))
                        .build());
            }
            return buildResponse(sessionId, sb.toString().trim(), toolsInvoked, proposals, snapshot);
        }

        int total = (int) toolsService.parseDouble(waveDiag.get("totalWaves"), 0);
        int failed = (int) toolsService.parseDouble(waveDiag.get("buildFailedCount"), 0);
        int manual = (int) toolsService.parseDouble(waveDiag.get("awaitingManualAllocationCount"), 0);
        int released = (int) toolsService.parseDouble(waveDiag.get("releasedToPickingCount"), 0);

        if (manual > 0 && waveDiag.get("waves") instanceof List<?> wList) {
            for (Object item : wList) {
                if (item instanceof Map<?, ?> m && "BUILT_AWAITING_ALLOCATION".equalsIgnoreCase(String.valueOf(m.get("status")))) {
                    String pendingWave = String.valueOf(m.get("waveNumber"));
                    proposals.add(CopilotActionProposal.builder()
                            .proposalId("PROP-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase())
                            .actionType("ALLOCATE_WAVE")
                            .title("Allocate Manual Wave " + pendingWave)
                            .description("Execute allocation and release " + pendingWave + " to Picking & Cartonization.")
                            .riskLevel("MEDIUM")
                            .parameters(Map.of("waveNumber", pendingWave))
                            .build());
                    break;
                }
            }
        }

        String summary = String.format(
                "Warehouse **%s** has **%d** scoped wave(s): **%d** released to Picking/Cartonization, **%d** awaiting manual supervisor allocation, and **%d** failed Wave Build rules.",
                warehouseId, total, released, manual, failed
        );
        return buildResponse(sessionId, summary, toolsInvoked, proposals, snapshot);
    }

    private Map<String, Object> dispatchTool(
            String tenantId,
            String warehouseId,
            String fnName,
            Map<String, Object> args,
            List<CopilotActionProposal> proposals) {
        return switch (fnName) {
            case "inspect_wave_execution" -> {
                Map<String, Object> res = toolsService.inspectWaveExecution(
                        tenantId, warehouseId, toolsService.str(args.get("waveNumber")));
                if (res.get("wave") instanceof Map<?, ?> wv
                        && "BUILT_AWAITING_ALLOCATION".equalsIgnoreCase(String.valueOf(wv.get("status")))) {
                    String wNo = String.valueOf(wv.get("waveNumber"));
                    proposals.add(CopilotActionProposal.builder()
                            .proposalId("PROP-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase())
                            .actionType("ALLOCATE_WAVE")
                            .title("Allocate Manual Wave " + wNo)
                            .description("Approve stock reservation and release " + wNo + " to Picking.")
                            .riskLevel("MEDIUM")
                            .parameters(Map.of("waveNumber", wNo))
                            .build());
                }
                yield res;
            }
            case "query_15_lottable_inventory" -> toolsService.queryLottableInventory(
                    tenantId,
                    warehouseId,
                    toolsService.str(args.get("skuCode")),
                    toolsService.str(args.get("locationPrefix")),
                    toolsService.str(args.get("requiredGradeLot07")),
                    args.get("expiringWithinDays") != null ? Integer.parseInt(String.valueOf(args.get("expiringWithinDays"))) : null
            );
            case "diagnose_print_spool_and_slips" -> toolsService.diagnosePrintSpoolAndPickSlips(tenantId, warehouseId);
            case "recommend_putaway_location" -> toolsService.recommendPutawayLocation(
                    tenantId,
                    warehouseId,
                    toolsService.str(args.get("skuCode")),
                    toolsService.str(args.get("itemType")),
                    toolsService.parseDouble(args.get("quantity"), 10.0),
                    toolsService.parseDouble(args.get("unitWeightKg"), 18.5),
                    toolsService.parseDouble(args.get("unitVolumeCbm"), 0.08)
            );
            default -> Map.of("error", "Unknown tool: " + fnName);
        };
    }

    private List buildOpenAiToolSchemas() {
        return List.of(
                Map.of(
                        "type", "function",
                        "function", Map.of(
                                "name", "inspect_wave_execution",
                                "description", "Inspect wave build status, SKU usability/lottable/inventory rule check results, and allocation state.",
                                "parameters", Map.of(
                                        "type", "object",
                                        "properties", Map.of(
                                                "waveNumber", Map.of("type", "string", "description", "Optional wave number like WV-2026-01")
                                        )
                                )
                        )
                ),
                Map.of(
                        "type", "function",
                        "function", Map.of(
                                "name", "query_15_lottable_inventory",
                                "description", "Search live inventory balances by SKU, location prefix, lottable07 grade, or expiring days.",
                                "parameters", Map.of(
                                        "type", "object",
                                        "properties", Map.of(
                                                "skuCode", Map.of("type", "string"),
                                                "locationPrefix", Map.of("type", "string"),
                                                "requiredGradeLot07", Map.of("type", "string"),
                                                "expiringWithinDays", Map.of("type", "integer")
                                        )
                                )
                        )
                ),
                Map.of(
                        "type", "function",
                        "function", Map.of(
                                "name", "diagnose_print_spool_and_slips",
                                "description", "Check Module 30 hardware printer spool jobs and Pick Slip spooling status.",
                                "parameters", Map.of("type", "object", "properties", Map.of())
                        )
                ),
                Map.of(
                        "type", "function",
                        "function", Map.of(
                                "name", "recommend_putaway_location",
                                "description", "Run SuggestedLocationEngine to recommend optimal putaway bin by item type, weight, and volume.",
                                "parameters", Map.of(
                                        "type", "object",
                                        "properties", Map.of(
                                                "skuCode", Map.of("type", "string"),
                                                "itemType", Map.of("type", "string"),
                                                "quantity", Map.of("type", "number"),
                                                "unitWeightKg", Map.of("type", "number"),
                                                "unitVolumeCbm", Map.of("type", "number")
                                        ),
                                        "required", List.of("skuCode")
                                )
                        )
                )
        );
    }

    private CopilotChatResponse buildResponse(
            String sessionId,
            String reply,
            List<String> toolsInvoked,
            List<CopilotActionProposal> proposals,
            Map<String, Object> snapshot) {
        return CopilotChatResponse.builder()
                .sessionId(sessionId)
                .reply(reply)
                .reasoningMode("DETERMINISTIC_INTENT_ENGINE")
                .toolsInvoked(toolsInvoked)
                .proposedActions(proposals)
                .structuredSnapshot(snapshot)
                .respondedAt(Instant.now())
                .build();
    }

    private String extractMatch(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        return m.find() ? m.group(1).toUpperCase() : "";
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) throw new IllegalArgumentException("X-Warehouse-Id header is required");
        return wh;
    }
}