package com.wms.inventory.stock.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "inventory_balances")
@CompoundIndex(
        name = "idx_tenant_wh_loc_lpn_sku_lot",
        def = "{'tenantId': 1, 'warehouseId': 1, 'locationCode': 1, 'lpn': 1, 'skuCode': 1, 'lotNumber': 1}",
        unique = true
)
@CompoundIndex(name = "idx_tenant_wh_sku_fefo", def = "{'tenantId': 1, 'warehouseId': 1, 'skuCode': 1, 'expiryDate': 1}")
public class InventoryBalance extends TenantAwareDocument {

    @NotBlank
    private String locationCode;               // e.g., STAGE-IN-01, ZONE_ROLL_RACK_01-A01-R01-B01

    @NotBlank
    private String lpn;                        // License Plate Number (or "LOOSE" for un-palletized pick-face stock)

    @NotBlank
    private String skuCode;

    private String skuDescription;

    @NotBlank
    private String uom;                        // EACH | CASE | KG | METER | ROLL

    // Optional sub-customer/brand owner inside a shared 3PL warehouse
    private String ownerCustomerCode;

    // Traceability & FEFO/FIFO Attributes
    private String lotNumber;                  // Defaults to "NONE" for non-lot-tracked items
    private LocalDate manufacturingDate;
    private LocalDate expiryDate;
    private List<String> serialNumbers;

    // 5 Enterprise WMS Inventory Buckets
    private Double onHandQty = 0.0;            // Physical stock in bin = available + reserved + blocked
    private Double availableQty = 0.0;         // Free stock eligible for allocation or replenishment
    private Double reservedQty = 0.0;          // Committed to Sales Orders / Waves / Knitting Orders
    private Double blockedQty = 0.0;           // Quarantined (QC_HOLD, DAMAGED, or Cycle Count freeze)
    private Double inTransitQty = 0.0;         // Stock en route (inter-warehouse or floor transfer)

    // AVAILABLE | QC_HOLD | DAMAGED_HOLD | BLOCKED | IN_TRANSIT
    private String stockStatus = "AVAILABLE";
    private String holdReason;

    private Instant lastMovementAt;

    // Customer-specific attributes (e.g., dyeLot, actualGsm, rollLengthMeters, coldChainTemp)
    private Map<String, Object> customAttributes;
    // 15-Attribute Lottable Metadata (lottable01 .. lottable15) propagated from ASN / GRN
    private Map<String, Object> lottables = new java.util.LinkedHashMap<>();
    private String lotxlocxid; // Composite SCE key: <lotNumber>|<locationCode>|<lpn>

    public String computeLotxLocxId() {
        String lot = (lotNumber != null && !lotNumber.isBlank()) ? lotNumber.trim() : "NONE";
        String loc = (locationCode != null && !locationCode.isBlank()) ? locationCode.trim() : "UNASSIGNED";
        String id = (lpn != null && !lpn.isBlank()) ? lpn.trim() : "NO_ID";
        this.lotxlocxid = lot + "|" + loc + "|" + id;
        return this.lotxlocxid;
    }
    public void recalculateOnHand() {
        double avail = availableQty != null ? availableQty : 0.0;
        double res = reservedQty != null ? reservedQty : 0.0;
        double blk = blockedQty != null ? blockedQty : 0.0;
        this.onHandQty = Math.round((avail + res + blk) * 1000.0) / 1000.0;

        if (blk > 0.0 && avail == 0.0 && res == 0.0) {
            if (!"QC_HOLD".equals(this.stockStatus) && !"DAMAGED_HOLD".equals(this.stockStatus)) {
                this.stockStatus = "BLOCKED";
            }
        } else if (avail > 0.0 || res > 0.0) {
            this.stockStatus = "AVAILABLE";
            this.holdReason = null;
        }
    }
}