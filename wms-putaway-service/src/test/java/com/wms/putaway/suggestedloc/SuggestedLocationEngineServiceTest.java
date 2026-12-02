package com.wms.putaway.suggestedloc;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.putaway.slotting.client.SlottingDataClient;
import com.wms.putaway.slotting.client.SlottingDataClient.SnapshotRow;
import com.wms.putaway.slotting.model.SkuVelocityProfile;
import com.wms.putaway.slotting.repository.SkuVelocityProfileRepository;
import com.wms.putaway.suggestedloc.dto.SuggestLocationRequest;
import com.wms.putaway.suggestedloc.dto.SuggestedLocationResponse;
import com.wms.putaway.suggestedloc.service.SuggestedLocationEngineService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SuggestedLocationEngineServiceTest {

    @Mock
    private SlottingDataClient dataClient;

    @Mock
    private SkuVelocityProfileRepository velocityRepository;

    @Mock
    private OutboxPublisher outboxPublisher;

    @InjectMocks
    private SuggestedLocationEngineService engineService;

    @BeforeEach
    void setUp() {
        TenantContext.setTenantId("CUST_TEXTILE_01");
        TenantContext.setWarehouseId("WH_BLR_01");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void recommendLocation_selectsSizedBulkLocationForTextileRollsAndRejectsColdOrUndersizedBins() {
        SnapshotRow coldBin = new SnapshotRow();
        coldBin.put("locationCode", "Z-COLD-A01-B1");
        coldBin.put("zoneCode", "COLD_STORAGE");
        coldBin.put("locationType", "STORAGE_BIN");
        coldBin.put("status", "AVAILABLE");
        coldBin.put("maxWeightKg", 2000.0);
        coldBin.put("maxVolumeCbm", 3.0);

        SnapshotRow tinyPickBin = new SnapshotRow();
        tinyPickBin.put("locationCode", "Z-PICK-A01-B1");
        tinyPickBin.put("zoneCode", "AMBIENT_PICK");
        tinyPickBin.put("locationType", "PICK_FACE");
        tinyPickBin.put("status", "AVAILABLE");
        tinyPickBin.put("maxWeightKg", 50.0);     // Too small for 185 kg incoming load
        tinyPickBin.put("maxVolumeCbm", 0.3);

        SnapshotRow bulkRollBay = new SnapshotRow();
        bulkRollBay.put("locationCode", "Z-BULK-A02-B1");
        bulkRollBay.put("zoneCode", "BULK_TEXTILE");
        bulkRollBay.put("aisleCode", "A02");
        bulkRollBay.put("rackCode", "R01");
        bulkRollBay.put("levelNumber", 1);
        bulkRollBay.put("locationType", "BULK_FLOOR");
        bulkRollBay.put("status", "AVAILABLE");
        bulkRollBay.put("maxWeightKg", 2500.0);
        bulkRollBay.put("maxVolumeCbm", 2.0);

        when(dataClient.fetchInventoryBalances("CUST_TEXTILE_01", "WH_BLR_01")).thenReturn(List.of());
        when(dataClient.fetchStorageLocations("CUST_TEXTILE_01", "WH_BLR_01"))
                .thenReturn(List.of(coldBin, tinyPickBin, bulkRollBay));

        SkuVelocityProfile profile = new SkuVelocityProfile();
        profile.setAbcVelocityClass("C");
        when(velocityRepository.findByTenantIdAndWarehouseIdAndSkuCode(
                "CUST_TEXTILE_01", "WH_BLR_01", "FAB-SJ-180GSM-GRG"))
                .thenReturn(Optional.of(profile));

        SuggestLocationRequest req = new SuggestLocationRequest();
        req.setSkuCode("FAB-SJ-180GSM-GRG");
        req.setItemType("TEXTILE_ROLL");
        req.setPackageSizeClass("LARGE_CARTON");
        req.setQuantity(10.0);
        req.setUnitWeightKg(18.5);
        req.setUnitVolumeCbm(0.08);

        SuggestedLocationResponse response = engineService.recommendLocation(req);

        assertNotNull(response.getPrimaryRecommendedLocation());
        assertEquals("Z-BULK-A02-B1", response.getPrimaryRecommendedLocation().getLocationCode());
        assertTrue(response.getAlternativeLocations().isEmpty());
        verify(outboxPublisher, times(1)).recordEvent(
                eq("CUST_TEXTILE_01"), eq("SuggestedLocation"), anyString(),
                eq("PUTAWAY_LOCATION_SUGGESTED"), eq("wms.putaway.tasks"), anyMap());
    }
}
