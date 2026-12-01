package com.wms.picking.cartonization.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "carton_types")
@CompoundIndex(name = "idx_tenant_wh_carton_code", def = "{'tenantId': 1, 'warehouseId': 1, 'cartonCode': 1}", unique = true)
public class CartonType extends TenantAwareDocument {

    @NotBlank
    private String cartonCode;                 // e.g., BOX-SMALL-30X20X15, BOX-MED-45X35X30, ROLL-WRAP-STD

    @NotBlank
    private String description;

    // CORRUGATED_BOX | POLY_MAILER | INSULATED_COLD_BOX | ROLL_WRAP | PALLET
    @NotBlank
    private String containerCategory;

    // Optional sub-customer/brand owner inside a shared 3PL warehouse (e.g., branded boxes)
    private String ownerCustomerCode;

    // Inner usable dimensions in centimeters
    @NotNull
    @Positive
    private Double innerLengthCm;

    @NotNull
    @Positive
    private Double innerWidthCm;

    @NotNull
    @Positive
    private Double innerHeightCm;

    // Empty carton weight & maximum product payload weight in kg
    @NotNull
    @PositiveOrZero
    private Double tareWeightKg;

    @NotNull
    @Positive
    private Double maxPayloadWeightKg;

    // Usable volume percentage (e.g., 85.0 reserves 15% space for bubble wrap / void fill)
    @Positive
    private Double maxFillPercent = 85.0;

    // Cost per carton used as tie-breaker to prefer cheaper containers
    @PositiveOrZero
    private Double unitCost = 0.0;

    private String currency = "INR";
    private String carrierContainerCode;       // e.g., FedEx/DHL/BlueDart packaging code
    private boolean active = true;

    private Map<String, Object> customAttributes;

    public double getTotalInnerVolumeCcm() {
        return innerLengthCm * innerWidthCm * innerHeightCm;
    }

    public double getUsableVolumeCcm() {
        double fill = (maxFillPercent != null && maxFillPercent > 0.0) ? Math.min(100.0, maxFillPercent) : 85.0;
        return getTotalInnerVolumeCcm() * (fill / 100.0);
    }
}