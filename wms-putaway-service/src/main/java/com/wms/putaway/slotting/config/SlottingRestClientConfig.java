package com.wms.putaway.slotting.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class SlottingRestClientConfig {

    @Bean("slottingCatalogClient")
    public RestClient slottingCatalogClient(
            @Value("${wms.services.catalog-url:http://localhost:8083}") String url) {
        return RestClient.builder().baseUrl(url).build();
    }

    @Bean("slottingInventoryClient")
    public RestClient slottingInventoryClient(
            @Value("${wms.services.inventory-url:http://localhost:8085}") String url) {
        return RestClient.builder().baseUrl(url).build();
    }

    @Bean("slottingPickingClient")
    public RestClient slottingPickingClient(
            @Value("${wms.services.picking-url:http://localhost:8088}") String url) {
        return RestClient.builder().baseUrl(url).build();
    }
}