package com.wms.picking.sorting.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "sort_sessions")
@CompoundIndex(name = "idx_tenant_wh_sort_no", def = "{'tenantId': 1, 'warehouseId': 1, 'sessionNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_sort_wave", def = "{'tenantId': 1, 'warehouseId': 1, 'waveNumber': 1, 'status': 1}")
public class SortSession extends TenantAwareDocument {

    @NotBlank
    private String sessionNumber;              // e.g., SRT-2026-4A91B2C0

    // BY_ORDER | BY_DESTINATION | BY_SKU
    @NotBlank
    private String sortMode;

    private String putWallOrSorterId;          // e.g., PUTWALL-01 or AUTO-SORTER-A
    private String waveNumber;
    private List<String> pickTaskNumbers = new ArrayList<>();
    private String ownerCustomerCode;          // Sub-customer/brand owner inside a shared 3PL warehouse

    private String priority;                   // SAME_DAY | URGENT | HIGH | NORMAL
    private String packStationCode;            // Destination packing bench (e.g., PACK-STN-01)

    private Double totalExpectedUnits = 0.0;
    private Double totalSortedUnits = 0.0;

    private List<SortChuteSummary> chutes = new ArrayList<>();
    private List<SortAllocationItem> items = new ArrayList<>();

    private String assignedOperatorId;
    private Instant startedAt;
    private Instant completedAt;

    // OPEN -> IN_PROGRESS -> COMPLETED | CANCELLED
    private String status;

    private String cancelReason;

    private Map<String, Object> customAttributes;
}