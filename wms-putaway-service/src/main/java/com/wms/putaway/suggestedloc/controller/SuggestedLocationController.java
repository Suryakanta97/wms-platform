package com.wms.putaway.suggestedloc.controller;

import com.wms.common.api.ApiResponse;
import com.wms.putaway.suggestedloc.dto.SuggestLocationRequest;
import com.wms.putaway.suggestedloc.dto.SuggestedLocationResponse;
import com.wms.putaway.suggestedloc.service.SuggestedLocationEngineService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/putaway/suggested-location")
@RequiredArgsConstructor
public class SuggestedLocationController {

    private final SuggestedLocationEngineService suggestedLocationService;

    @PostMapping("/recommend")
    public ResponseEntity<ApiResponse<SuggestedLocationResponse>> recommendLocation(
            @Valid @RequestBody SuggestLocationRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                suggestedLocationService.recommendLocation(request),
                "Optimal storage location calculated from item type and location capacity"));
    }

    @PostMapping("/recommend-batch")
    public ResponseEntity<ApiResponse<List<SuggestedLocationResponse>>> recommendBatch(
            @Valid @RequestBody List<SuggestLocationRequest> requests) {
        List<SuggestedLocationResponse> results = requests.stream()
                .map(suggestedLocationService::recommendLocation)
                .toList();
        return ResponseEntity.ok(ApiResponse.ok(
                results, "Batch storage location recommendations calculated"));
    }
}