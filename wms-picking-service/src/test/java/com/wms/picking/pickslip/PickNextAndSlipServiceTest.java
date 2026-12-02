package com.wms.picking.pickslip;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.picking.pickslip.client.PickSlipPrinterSpoolClient;
import com.wms.picking.pickslip.dto.GeneratePickSlipRequest;
import com.wms.picking.pickslip.model.PickSlipDocument;
import com.wms.picking.pickslip.repository.PickSlipRepository;
import com.wms.picking.pickslip.service.PickNextAndSlipService;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PickNextAndSlipServiceTest {

    @Mock
    private MongoTemplate mongoTemplate;

    @Mock
    private PickSlipRepository pickSlipRepository;

    @Mock
    private OutboxPublisher outboxPublisher;

    @Mock
    private PickSlipPrinterSpoolClient printerSpoolClient;

    @InjectMocks
    private PickNextAndSlipService pickNextAndSlipService;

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
    void generatePickSlip_ordersSerpentineWalkAndAutoSpoolsToPrinter() {
        Document t1 = new Document();
        t1.put("pickTaskNumber", "PK-002");
        t1.put("waveNumber", "WV-2026-01");
        t1.put("orderNumber", "SO-2026-1001");
        t1.put("zoneCode", "ZONE_A");
        t1.put("locationCode", "Z-PICK-A02-B1");
        t1.put("lpn", "LPN-202");
        t1.put("skuCode", "SKU-B");
        t1.put("targetQty", 3.0);
        t1.put("status", "OPEN");

        Document t2 = new Document();
        t2.put("pickTaskNumber", "PK-001");
        t2.put("waveNumber", "WV-2026-01");
        t2.put("orderNumber", "SO-2026-1001");
        t2.put("zoneCode", "ZONE_A");
        t2.put("locationCode", "Z-PICK-A01-B1");
        t2.put("lpn", "LPN-101");
        t2.put("skuCode", "SKU-A");
        t2.put("targetQty", 4.0);
        t2.put("status", "OPEN");

        when(mongoTemplate.find(any(Query.class), eq(Document.class), eq("pick_tasks")))
                .thenReturn(List.of(t1, t2));

        when(pickSlipRepository.save(any(PickSlipDocument.class)))
                .thenAnswer(inv -> {
                    PickSlipDocument d = inv.getArgument(0);
                    if (d.getId() == null) d.setId("pslp-id-1");
                    return d;
                });

        when(printerSpoolClient.spoolPickSlipToPrinter(
                eq("CUST_TEXTILE_01"), eq("WH_BLR_01"), any(PickSlipDocument.class),
                eq("PICK-DESK-01"), isNull(), eq(1), anyString()))
                .thenReturn(new PickSlipPrinterSpoolClient.SpoolDispatchResult(
                        true, "PRT-2026-9999", "PRINTER-PICK-01", null));

        GeneratePickSlipRequest req = new GeneratePickSlipRequest();
        req.setWaveNumber("WV-2026-01");
        req.setAssignedPickerId("OP_PICK_01");
        req.setAutoSpoolToPrinter(true);

        PickSlipDocument slip = pickNextAndSlipService.generatePickSlip(req);

        assertEquals("SPOOLED", slip.getPrintSpoolStatus());
        assertEquals("PRT-2026-9999", slip.getPrintSpoolJobNumber());
        assertEquals("PRINTER-PICK-01", slip.getAssignedPrinterCode());
        assertEquals(2, slip.getTotalPickLines());
        assertEquals(7.0, slip.getTotalUnitsToPick());
        // Aisle A01 must come first in serpentine walk order
        assertEquals("Z-PICK-A01-B1", slip.getLines().getFirst().getLocationCode());
        assertNotNull(slip.getPrintableHandoverSheet());
        assertTrue(slip.getPrintableHandoverSheet().contains("WAREHOUSE PICK SLIP"));
    }
}
