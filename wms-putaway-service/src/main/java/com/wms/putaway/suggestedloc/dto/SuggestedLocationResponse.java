package com.wms.putaway.suggestedloc.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SuggestedLocationResponse {

    private String suggestionId;
    private String skuCode;
    private String itemType;
    private Double requestedQuantity;
    private Double totalIncomingWeightKg;
    private Double totalIncomingVolumeCbm;
    private String skuVelocityClass;           // A | B | C

    private SuggestedLocationCandidate primaryRecommendedLocation;
    private List<SuggestedLocationCandidate> alternativeLocations;
    private Instant evaluatedAt;
}