package com.wms.rules.service;

import com.wms.rules.model.TenantRule;
import com.wms.rules.model.WmsRuleFact;
import com.wms.rules.repository.TenantRuleRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.kie.api.KieBase;
import org.kie.api.builder.Message;
import org.kie.api.builder.Results;
import org.kie.api.io.ResourceType;
import org.kie.api.runtime.StatelessKieSession;
import org.kie.internal.utils.KieHelper;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class TenantDroolsEngineService {

    private final TenantRuleRepository ruleRepository;

    // Cache key: "{tenantId}:{domain}" -> compiled thread-safe KieBase
    private final ConcurrentHashMap<String, KieBase> kieBaseCache = new ConcurrentHashMap<>();

    public WmsRuleFact evaluate(String tenantId, String domain, WmsRuleFact fact) {
        fact.setTenantId(tenantId);
        String cacheKey = buildCacheKey(tenantId, domain);

        KieBase kieBase = kieBaseCache.computeIfAbsent(cacheKey, k -> compileTenantRules(tenantId, domain));
        if (kieBase == null) {
            // Safe default when a tenant has not configured custom DRL rules yet
            fact.setRecommendedStrategy("FIFO");
            fact.setTargetZone("ZONE_GENERAL");
            fact.setMatchedRuleName("DEFAULT_FALLBACK");
            return fact;
        }

        // StatelessKieSession is lightweight and safe for Java 21 Virtual Threads
        StatelessKieSession session = kieBase.newStatelessKieSession();
        session.execute(fact);

        if (fact.getRecommendedStrategy() == null) {
            fact.setRecommendedStrategy("FIFO");
        }
        return fact;
    }

    public void evictTenantCache(String tenantId) {
        kieBaseCache.keySet().removeIf(key -> key.startsWith(tenantId + ":"));
        log.info("Evicted compiled Drools KieBase cache for tenant={}", tenantId);
    }

    private KieBase compileTenantRules(String tenantId, String domain) {
        List<TenantRule> activeRules = ruleRepository.findByTenantId(tenantId).stream()
                .filter(r -> domain.equalsIgnoreCase(r.getDomain())
                        && "ACTIVE".equalsIgnoreCase(r.getStatus())
                        && r.getDmnOrRuleJson() != null
                        && !r.getDmnOrRuleJson().isBlank())
                .toList();

        if (activeRules.isEmpty()) {
            return null;
        }

        KieHelper kieHelper = new KieHelper();
        for (int i = 0; i < activeRules.size(); i++) {
            String drlContent = activeRules.get(i).getDmnOrRuleJson();
            kieHelper.addContent(drlContent, ResourceType.DRL);
        }

        Results results = kieHelper.verify();
        if (results.hasMessages(Message.Level.ERROR)) {
            String errors = results.getMessages(Message.Level.ERROR).stream()
                    .map(Message::getText)
                    .collect(Collectors.joining("; "));
            throw new IllegalStateException("DRL compilation failed for tenant=" + tenantId + ": " + errors);
        }

        log.info("Compiled {} active Drools rule(s) for tenant={} domain={}", activeRules.size(), tenantId, domain);
        return kieHelper.build();
    }

    private String buildCacheKey(String tenantId, String domain) {
        return tenantId + ":" + domain.toUpperCase();
    }
}