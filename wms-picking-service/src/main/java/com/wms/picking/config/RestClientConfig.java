package com.wms.picking.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class RestClientConfig {

    @Bean("catalogRestClient")
    public RestClient catalogRestClient(@Value("${wms.services.catalog-url}") String catalogBaseUrl) {
        return RestClient.builder().baseUrl(catalogBaseUrl).build();
    }
}