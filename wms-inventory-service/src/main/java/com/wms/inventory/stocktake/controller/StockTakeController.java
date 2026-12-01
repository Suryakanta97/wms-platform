package com.wms.inventory.stocktake.controller;

import com.wms.common.api.ApiResponse;
import com.wms.inventory.stocktake.dto.AddFoundStockTagRequest;
import com.wms.inventory.stocktake.dto.CreateStockTakeCampaignRequest;
import com.wms.inventory.stocktake.dto.ReconcileAndPostStockTakeRequest;
import com.wms.inventory.stocktake.dto.SubmitZoneSheetCountsRequest;
import com.wms.inventory.stocktake.dto.ZoneSheetWorksheetView;
import com.wms.inventory.stocktake.model.StockTakeCampaign;
import com.wms.inventory.stocktake.model.StockTakeZoneSheet;
import com.wms.inventory.stocktake.service.StockTakeService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/inventory/stock-takes")
@RequiredArgsConstructor
public class StockTakeController {

    private final StockTakeService stockTakeService;

    // --- Campaign Endpoints ---
    @PostMapping("/campaigns")
    public ResponseEntity<ApiResponse<StockTakeCampaign>> launchCampaign(
            @Valid @RequestBody CreateStockTakeCampaignRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                stockTakeService.launchCampaign(request),
                "Stock take physical inventory campaign launched"));
    }

    @GetMapping("/campaigns")
    public ResponseEntity<ApiResponse<List<StockTakeCampaign>>> listCampaigns(
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                stockTakeService.listCampaigns(status), "Stock take campaigns retrieved"));
    }

    @GetMapping("/campaigns/{campaignNumber}")
    public ResponseEntity<ApiResponse<StockTakeCampaign>> getCampaign(@PathVariable String campaignNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                stockTakeService.getByCampaignNumber(campaignNumber), "Stock take campaign retrieved"));
    }

    @GetMapping("/campaigns/{campaignNumber}/sheets")
    public ResponseEntity<ApiResponse<List<StockTakeZoneSheet>>> listCampaignSheets(
            @PathVariable String campaignNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                stockTakeService.listCampaignSheets(campaignNumber), "Campaign zone sheets retrieved"));
    }

    @PostMapping("/campaigns/{campaignNumber}/reconcile")
    public ResponseEntity<ApiResponse<StockTakeCampaign>> reconcileAndPost(
            @PathVariable String campaignNumber,
            @Valid @RequestBody ReconcileAndPostStockTakeRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                stockTakeService.reconcileAndPostCampaign(campaignNumber, request),
                "Stock take campaign reconciliation processed"));
    }

    @PostMapping("/campaigns/{campaignNumber}/cancel")
    public ResponseEntity<ApiResponse<StockTakeCampaign>> cancelCampaign(
            @PathVariable String campaignNumber,
            @RequestBody(required = false) Map<String, String> body) {
        String reason = body != null ? body.get("reason") : "Cancelled";
        return ResponseEntity.ok(ApiResponse.ok(
                stockTakeService.cancelCampaign(campaignNumber, reason), "Stock take campaign cancelled"));
    }

    // --- Zone Count Sheet & Floor Tag Endpoints ---
    @GetMapping("/sheets/{sheetNumber}")
    public ResponseEntity<ApiResponse<StockTakeZoneSheet>> getSheet(@PathVariable String sheetNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                stockTakeService.getBySheetNumber(sheetNumber), "Zone count sheet retrieved"));
    }

    @GetMapping("/sheets/{sheetNumber}/worksheet")
    public ResponseEntity<ApiResponse<ZoneSheetWorksheetView>> getWorksheet(@PathVariable String sheetNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                stockTakeService.getZoneSheetWorksheet(sheetNumber), "RF zone count worksheet retrieved"));
    }

    @PostMapping("/sheets/{sheetNumber}/submit")
    public ResponseEntity<ApiResponse<StockTakeZoneSheet>> submitCounts(
            @PathVariable String sheetNumber,
            @Valid @RequestBody SubmitZoneSheetCountsRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                stockTakeService.submitZoneSheetCounts(sheetNumber, request),
                "Zone sheet physical counts recorded"));
    }

    @PostMapping("/sheets/{sheetNumber}/found-stock")
    public ResponseEntity<ApiResponse<StockTakeZoneSheet>> addFoundStock(
            @PathVariable String sheetNumber,
            @Valid @RequestBody AddFoundStockTagRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                stockTakeService.addFoundUnrecordedTag(sheetNumber, request),
                "Unrecorded found inventory tag registered"));
    }
}