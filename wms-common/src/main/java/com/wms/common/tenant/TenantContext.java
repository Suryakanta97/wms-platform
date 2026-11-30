package com.wms.common.tenant;

public final class TenantContext {

    private static final ThreadLocal<String> TENANT_ID = new ThreadLocal<>();
    private static final ThreadLocal<String> WAREHOUSE_ID = new ThreadLocal<>();

    private TenantContext() {}

    public static void setTenantId(String tenantId) {
        TENANT_ID.set(tenantId);
    }

    public static String getTenantId() {
        String tenantId = TENANT_ID.get();
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalStateException("Missing mandatory tenantId in TenantContext");
        }
        return tenantId;
    }

    public static void setWarehouseId(String warehouseId) {
        WAREHOUSE_ID.set(warehouseId);
    }

    public static String getWarehouseId() {
        return WAREHOUSE_ID.get();
    }

    public static void clear() {
        TENANT_ID.remove();
        WAREHOUSE_ID.remove();
    }
}
