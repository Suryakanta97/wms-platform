package com.wms.analytics.ai.dto;

import lombok.Data;

@Data
public class RunDemandForecastRequest {

    private String skuCode;                    // Optional single SKU filter; null = forecast all active SKUs
    private Integer trainingWindowDays = 30;
    private Integer horizonDays = 14;
    private Double alphaLevelSmoothing = 0.35; // Holt level smoothing constant (0 < alpha < 1)
    private Double betaTrendSmoothing = 0.15;  // Holt trend smoothing constant (0 < beta < 1)
}