package com.wms.common.config;

import com.wms.common.model.TenantAwareDocument;
import com.wms.common.tenant.TenantContext;
import org.springframework.data.mongodb.core.mapping.event.AbstractMongoEventListener;
import org.springframework.data.mongodb.core.mapping.event.BeforeConvertEvent;
import org.springframework.stereotype.Component;

@Component
public class TenantMongoEventListener extends AbstractMongoEventListener<TenantAwareDocument> {

    @Override
    public void onBeforeConvert(BeforeConvertEvent<TenantAwareDocument> event) {
        TenantAwareDocument doc = event.getSource();
        String activeTenant = TenantContext.getTenantId();

        if (doc.getTenantId() == null || doc.getTenantId().isBlank()) {
            doc.setTenantId(activeTenant);
        } else if (!doc.getTenantId().equals(activeTenant)) {
            throw new SecurityException(
                    "Cross-tenant write blocked: document tenantId=" + doc.getTenantId() + " != context tenantId=" + activeTenant
            );
        }

        if ((doc.getWarehouseId() == null || doc.getWarehouseId().isBlank()) && TenantContext.getWarehouseId() != null) {
            doc.setWarehouseId(TenantContext.getWarehouseId());
        }
    }
}