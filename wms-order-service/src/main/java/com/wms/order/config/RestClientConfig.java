package com.wms.order.config;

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

    @Bean("inventoryRestClient")
    public RestClient inventoryRestClient(@Value("${wms.services.inventory-url}") String inventoryBaseUrl) {
        return RestClient.builder().baseUrl(inventoryBaseUrl).build();
    }
}