package com.wms.catalog.service;

import com.wms.catalog.model.BusinessPartner;
import com.wms.catalog.model.SkuItem;
import com.wms.catalog.model.StorageLocation;
import com.wms.catalog.repository.BusinessPartnerRepository;
import com.wms.catalog.repository.SkuItemRepository;
import com.wms.catalog.repository.StorageLocationRepository;
import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class MasterDataService {

    private final SkuItemRepository skuRepository;
    private final StorageLocationRepository locationRepository;
    private final BusinessPartnerRepository partnerRepository;
    private final OutboxPublisher outboxPublisher;

    @Transactional
    public SkuItem createSku(SkuItem sku) {
        String tenantId = TenantContext.getTenantId();
        skuRepository.findByTenantIdAndSkuCode(tenantId, sku.getSkuCode())
                .ifPresent(s -> {
                    throw new IllegalArgumentException("SKU already exists for tenant: " + sku.getSkuCode());
                });
        sku.setTenantId(tenantId);
        SkuItem saved = skuRepository.save(sku);

        outboxPublisher.recordEvent(
                tenantId, "SkuItem", saved.getId(), "SKU_CREATED", "wms.catalog.events",
                Map.of("tenantId", tenantId, "skuCode", saved.getSkuCode(), "storageClass", String.valueOf(saved.getStorageClass()))
        );
        return saved;
    }

    public List<SkuItem> listSkus() {
        return skuRepository.findByTenantId(TenantContext.getTenantId());
    }

    public SkuItem getSkuByCode(String skuCode) {
        return skuRepository.findByTenantIdAndSkuCode(TenantContext.getTenantId(), skuCode)
                .orElseThrow(() -> new IllegalArgumentException("SKU not found: " + skuCode));
    }

    @Transactional
    public StorageLocation createLocation(StorageLocation location) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId(location.getWarehouseId());
        location.setTenantId(tenantId);
        location.setWarehouseId(warehouseId);

        locationRepository.findByTenantIdAndWarehouseIdAndLocationCode(tenantId, warehouseId, location.getLocationCode())
                .ifPresent(l -> {
                    throw new IllegalArgumentException("Location already exists: " + location.getLocationCode());
                });
        return locationRepository.save(location);
    }

    public List<StorageLocation> listLocations(String warehouseId, String locationType) {
        String tenantId = TenantContext.getTenantId();
        String wh = requireWarehouseId(warehouseId);
        if (locationType != null && !locationType.isBlank()) {
            return locationRepository.findByTenantIdAndWarehouseIdAndLocationTypeAndLockedFalse(tenantId, wh, locationType);
        }
        return locationRepository.findByTenantIdAndWarehouseId(tenantId, wh);
    }

    public BusinessPartner createPartner(BusinessPartner partner) {
        String tenantId = TenantContext.getTenantId();
        partner.setTenantId(tenantId);
        partnerRepository.findByTenantIdAndPartnerTypeAndPartnerCode(tenantId, partner.getPartnerType(), partner.getPartnerCode())
                .ifPresent(p -> {
                    throw new IllegalArgumentException("Business partner already exists: " + partner.getPartnerCode());
                });
        return partnerRepository.save(partner);
    }

    public List<BusinessPartner> listPartnersByType(String partnerType) {
        return partnerRepository.findByTenantIdAndPartnerType(TenantContext.getTenantId(), partnerType.toUpperCase());
    }

    private String requireWarehouseId(String payloadWh) {
        String wh = (payloadWh != null && !payloadWh.isBlank()) ? payloadWh : TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header or warehouseId field is required");
        }
        return wh;
    }
}