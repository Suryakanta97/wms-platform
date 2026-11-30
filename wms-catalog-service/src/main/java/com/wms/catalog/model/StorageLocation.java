package com.wms.catalog.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "storage_locations")
@CompoundIndex(name = "idx_tenant_wh_loc", def = "{'tenantId': 1, 'warehouseId': 1, 'locationCode': 1}", unique = true)
public class StorageLocation extends TenantAwareDocument {

    @NotBlank
    private String locationCode;       // e.g., Z01-A02-R03-B04

    @NotBlank
    private String zoneCode;           // e.g., ZONE_CHILLED, ZONE_YARN, ZONE_PICK

    private String aisle;
    private String rack;
    private String level;
    private String bin;

    @NotBlank
    private String locationType;       // DOCK | RECEIVING | QC_HOLD | RESERVE | PICKING | KNITTING_FLOOR | STAGING

    private String storageClass;       // AMBIENT | CHILLED | HAZMAT | HIGH_VALUE | ROLL_RACK
    private Integer pickSequence;      // Used by Picking Service for serpentine pick-path sorting
    private Double maxWeightKg;
    private Double maxVolumeCbm;
    private Integer maxLpnCapacity;

    // Optional: pin a bin exclusively to a specific sub-customer/brand inside a shared 3PL warehouse
    private String dedicatedCustomerCode;

    private boolean locked = false;    // True during cycle count or physical damage block
    private String lockReason;
}