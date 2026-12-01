package com.wms.shipping.loading.model;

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
@Document(collection = "loading_verification_sessions")
@CompoundIndex(name = "idx_tenant_wh_ldv_no", def = "{'tenantId': 1, 'warehouseId': 1, 'verificationNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_ldv_load", def = "{'tenantId': 1, 'warehouseId': 1, 'loadNumber': 1, 'status': 1}")
public class LoadingVerificationSession extends TenantAwareDocument {

    @NotBlank
    private String verificationNumber;         // e.g., LDV-2026-8F12A09B

    @NotBlank
    private String loadNumber;                 // Linked Module 21 TruckLoad

    private String ownerCustomerCode;          // Sub-customer/brand owner inside a shared 3PL warehouse
    private String carrierCode;
    private String routeCode;

    // Physical Dock & Vehicle Coordinates
    @NotBlank
    private String outboundDockDoorCode;       // e.g., DOCK-OUT-01

    @NotBlank
    private String vehicleNumber;              // e.g., KA-01-HG-7890

    private String driverName;

    // Customer/route policy: if true, enforces strict LIFO loading sequence (1 -> 2 -> ... -> N)
    private boolean enforceLoadingSequence = false;

    // Counts & Weight Verification
    private Integer totalExpectedUnits = 0;
    private Integer totalVerifiedUnits = 0;
    private Integer totalShortUnits = 0;
    private Double totalVerifiedWeightKg = 0.0;

    // Trailer Security Seal (applied upon completion)
    private String trailerSealNumber;
    private String sealVerificationRemarks;

    private List<LoadedUnitScanRecord> units = new ArrayList<>();
    private List<LoadingExceptionLog> exceptions = new ArrayList<>();

    private String leadLoaderOperatorId;
    private Instant startedAt;
    private Instant completedAt;

    // READY_FOR_LOADING -> LOADING_IN_PROGRESS -> VERIFIED_AND_SEALED | CANCELLED
    private String status;

    private Map<String, Object> customAttributes;
}