package com.wms.putaway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class RestClientConfig {

    @Bean("rulesRestClient")
    public RestClient rulesRestClient(@Value("${wms.services.rules-url}") String rulesBaseUrl) {
        return RestClient.builder().baseUrl(rulesBaseUrl).build();
    }

    @Bean("catalogRestClient")
    public RestClient catalogRestClient(@Value("${wms.services.catalog-url}") String catalogBaseUrl) {
        return RestClient.builder().baseUrl(catalogBaseUrl).build();
    }

    @Bean("inventoryRestClient")
    public RestClient inventoryRestClient(@Value("${wms.services.inventory-url}") String inventoryBaseUrl) {
        return RestClient.builder().baseUrl(inventoryBaseUrl).build();
    }
}