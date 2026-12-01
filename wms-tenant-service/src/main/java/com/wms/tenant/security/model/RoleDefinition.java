package com.wms.tenant.security.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "security_role_definitions")
@CompoundIndex(name = "idx_tenant_role_code", def = "{'tenantId': 1, 'roleCode': 1}", unique = true)
public class RoleDefinition extends TenantAwareDocument {

    @NotBlank
    private String roleCode;                   // e.g., WAREHOUSE_ADMIN, RF_FLOOR_OPERATOR, INVENTORY_CONTROLLER

    @NotBlank
    private String roleName;

    private String description;

    // Granular WMS permission keys (e.g., PICK_EXECUTE, SHIPMENT_DISPATCH, INVENTORY_ADJUST_APPROVE, *)
    private List<String> permissions = new ArrayList<>();

    // Financial & Inventory Approval Caps (enforced during Cycle Count, Stock Take, RMA Credit & Billing sign-off)
    private Double maxAdjustmentApprovalValue = 0.0;
    private Double maxCreditMemoApprovalAmount = 0.0;
    private boolean canOverrideHoldOrValidation = false;

    private boolean systemBuiltIn = false;
    private boolean active = true;

    private Map<String, Object> customAttributes;
}