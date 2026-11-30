package com.wms.rules.model;

import com.wms.common.model.TenantAwareDocument;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "tenant_rules")
public class TenantRule extends TenantAwareDocument {
    private String domain;
    private String ruleName;
    private String strategy;
    private Integer ruleVersion;
    private String status;
    private String dmnOrRuleJson;
}
