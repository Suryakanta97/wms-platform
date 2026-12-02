package com.wms.order.orchestration.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class WaveOrchestrationClientConfig {

    @Bean("waveCatalogClient")
    public RestClient waveCatalogClient(
            @Value("${wms.services.catalog-url:http://localhost:8083}") String url) {
        return RestClient.builder().baseUrl(url).build();
    }

    @Bean("waveInventoryClient")
    public RestClient waveInventoryClient(
            @Value("${wms.services.inventory-url:http://localhost:8085}") String url) {
        return RestClient.builder().baseUrl(url).build();
    }

    @Bean("wavePickingClient")
    public RestClient wavePickingClient(
            @Value("${wms.services.picking-url:http://localhost:8088}") String url) {
        return RestClient.builder().baseUrl(url).build();
    }
}