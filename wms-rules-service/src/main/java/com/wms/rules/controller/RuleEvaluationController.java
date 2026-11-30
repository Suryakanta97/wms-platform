package com.wms.rules.controller;

import com.wms.common.api.ApiResponse;
import com.wms.common.tenant.TenantContext;
import com.wms.rules.model.TenantRule;
import com.wms.rules.model.WmsRuleFact;
import com.wms.rules.repository.TenantRuleRepository;
import com.wms.rules.service.TenantDroolsEngineService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/rules/evaluate")
@RequiredArgsConstructor
public class RuleEvaluationController {

    private final TenantRuleRepository ruleRepository;
    private final TenantDroolsEngineService droolsEngineService;

    @PostMapping("/{domain}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> evaluate(
            @PathVariable String domain,
            @RequestBody Map<String, Object> facts) {
        String tenantId = TenantContext.getTenantId();
        List<TenantRule> rules = ruleRepository.findByTenantId(tenantId).stream()
                .filter(r -> domain.equalsIgnoreCase(r.getDomain()) && "ACTIVE".equalsIgnoreCase(r.getStatus()))
                .toList();

        String activeStrategy = rules.isEmpty() ? "FIFO" : rules.getFirst().getStrategy();
        return ResponseEntity.ok(ApiResponse.ok(
                Map.of("tenantId", tenantId, "domain", domain, "appliedStrategy", activeStrategy, "inputFacts", facts),
                "Rule evaluated for tenant"
        ));
    }

    @PostMapping("kafka/{domain}")
    public ResponseEntity<ApiResponse<WmsRuleFact>> evaluate(
            @PathVariable String domain,
            @RequestBody WmsRuleFact fact) {
        String tenantId = TenantContext.getTenantId();
        WmsRuleFact result = droolsEngineService.evaluate(tenantId, domain, fact);
        return ResponseEntity.ok(ApiResponse.ok(result, "Drools rules evaluated for tenant " + tenantId));
    }
}
