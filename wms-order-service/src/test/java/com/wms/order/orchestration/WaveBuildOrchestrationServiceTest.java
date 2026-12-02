package com.wms.order.orchestration;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.order.orchestration.dto.CreateScopedWaveRequest;
import com.wms.order.orchestration.model.StorerWaveAllocationPolicy;
import com.wms.order.orchestration.model.WaveBuildExecutionRecord;
import com.wms.order.orchestration.repository.StorerWaveAllocationPolicyRepository;
import com.wms.order.orchestration.repository.WaveBuildExecutionRepository;
import com.wms.order.orchestration.service.WaveBuildOrchestrationService;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WaveBuildOrchestrationServiceTest {

    @Mock
    private StorerWaveAllocationPolicyRepository policyRepository;

    @Mock
    private WaveBuildExecutionRepository waveExecRepository;

    @Mock
    private MongoTemplate mongoTemplate;

    @Mock
    private RestClient catalogClient;

    @Mock
    private RestClient inventoryClient;

    @Mock
    private RestClient pickingClient;

    @Mock
    private OutboxPublisher outboxPublisher;

    private WaveBuildOrchestrationService orchestrationService;

    @BeforeEach
    void setUp() {
        TenantContext.setTenantId("CUST_TEXTILE_01");
        TenantContext.setWarehouseId("WH_BLR_01");
        orchestrationService = new WaveBuildOrchestrationService(
                policyRepository, waveExecRepository, mongoTemplate,
                catalogClient, inventoryClient, pickingClient, outboxPublisher
        );
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void createScopedWave_executesBuildRulesAndPausesForManualStorerPolicy() {
        Document order = new Document();
        order.put("orderNumber", "SO-2026-1001");
        order.put("ownerCustomerCode", "CUST_TEXTILE_01");
        order.put("status", "CREATED");
        order.put("lines", List.of(Map.of("skuCode", "FAB-SJ-180GSM-GRG", "orderedQty", 5.0)));

        when(mongoTemplate.find(any(Query.class), eq(Document.class), eq("sales_orders")))
                .thenReturn(List.of(order));

        StorerWaveAllocationPolicy manualPolicy = new StorerWaveAllocationPolicy();
        manualPolicy.setTenantId("CUST_TEXTILE_01");
        manualPolicy.setWarehouseId("WH_BLR_01");
        manualPolicy.setOwnerCustomerCode("CUST_TEXTILE_01");
        manualPolicy.setSkuCode("*");
        manualPolicy.setAllocationMode("MANUAL");
        manualPolicy.setRequireSkuActiveForBuild(false);
        manualPolicy.setMandatoryLottables(List.of("lottable01", "lottable07"));
        manualPolicy.setRequiredLottableValues(Map.of("lottable07", "GRADE_A"));

        when(policyRepository.findByTenantIdAndWarehouseIdAndOwnerCustomerCodeAndSkuCode(
                "CUST_TEXTILE_01", "WH_BLR_01", "CUST_TEXTILE_01", "*"))
                .thenReturn(Optional.of(manualPolicy));
        when(policyRepository.findByTenantIdAndWarehouseIdAndOwnerCustomerCodeAndSkuCode(
                "CUST_TEXTILE_01", "WH_BLR_01", "CUST_TEXTILE_01", "FAB-SJ-180GSM-GRG"))
                .thenReturn(Optional.empty());

        when(waveExecRepository.save(any(WaveBuildExecutionRecord.class)))
                .thenAnswer(inv -> {
                    WaveBuildExecutionRecord rec = inv.getArgument(0);
                    if (rec.getId() == null) rec.setId("wv-id-1");
                    return rec;
                });
        when(waveExecRepository.findByTenantIdAndWarehouseIdAndWaveNumber(
                eq("CUST_TEXTILE_01"), eq("WH_BLR_01"), anyString()))
                .thenAnswer(inv -> {
                    WaveBuildExecutionRecord rec = new WaveBuildExecutionRecord();
                    rec.setId("wv-id-1");
                    rec.setTenantId("CUST_TEXTILE_01");
                    rec.setWarehouseId("WH_BLR_01");
                    rec.setWaveNumber(inv.getArgument(2));
                    rec.setOwnerCustomerCode("CUST_TEXTILE_01");
                    rec.setFilterSkuCode("FAB-SJ-180GSM-GRG");
                    rec.setFilterLocationCode("Z-BULK");
                    rec.setIncludedOrderNumbers(List.of("SO-2026-1001"));
                    rec.setTotalRequestedWaveUnits(5.0);
                    return Optional.of(rec);
                });

        // Mock RestClient GET /api/v1/inventory/balances
        RestClient.RequestHeadersUriSpec uriSpec = mock(RestClient.RequestHeadersUriSpec.class);
        RestClient.RequestHeadersSpec headersSpec = mock(RestClient.RequestHeadersSpec.class);
        RestClient.ResponseSpec responseSpec = mock(RestClient.ResponseSpec.class);

        when(inventoryClient.get()).thenReturn(uriSpec);
        when(uriSpec.uri("/api/v1/inventory/balances")).thenReturn(headersSpec);
        when(headersSpec.header(anyString(), anyString())).thenReturn(headersSpec);
        when(headersSpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.body(Map.class)).thenReturn(Map.of(
                "data", List.of(Map.of(
                        "ownerCustomerCode", "CUST_TEXTILE_01",
                        "skuCode", "FAB-SJ-180GSM-GRG",
                        "locationCode", "Z-BULK-A02-B1",
                        "stockStatus", "AVAILABLE",
                        "availableQty", 10.0,
                        "lotNumber", "LOT-2026-A1",
                        "expiryDate", "2027-11-25",
                        "lottables", Map.of("lottable01", "LOT-2026-A1", "lottable07", "GRADE_A")
                ))
        ));

        CreateScopedWaveRequest req = new CreateScopedWaveRequest();
        req.setOwnerCustomerCode("CUST_TEXTILE_01");
        req.setSkuCode("FAB-SJ-180GSM-GRG");
        req.setLocationCode("Z-BULK");
        req.setAutoBuildImmediately(true);

        WaveBuildExecutionRecord result = orchestrationService.createScopedWave(req);

        assertEquals("BUILT_AWAITING_ALLOCATION", result.getStatus());
        assertEquals(10.0, result.getEligibleInventoryUnitsFound());
        assertEquals(3, result.getWaveBuildRuleResults().size());
        assertTrue(result.getWaveBuildRuleResults().stream().allMatch(WaveBuildExecutionRecord.RuleCheckResult::isPassed));
    }
}
