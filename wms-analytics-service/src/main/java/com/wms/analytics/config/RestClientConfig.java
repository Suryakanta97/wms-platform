package com.wms.analytics.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class RestClientConfig {

    @Bean("catalogRestClient")
    public RestClient catalogRestClient(@Value("${wms.services.catalog-url}") String url) {
        return RestClient.builder().baseUrl(url).build();
    }

    @Bean("inboundRestClient")
    public RestClient inboundRestClient(@Value("${wms.services.inbound-url}") String url) {
        return RestClient.builder().baseUrl(url).build();
    }

    @Bean("inventoryRestClient")
    public RestClient inventoryRestClient(@Value("${wms.services.inventory-url}") String url) {
        return RestClient.builder().baseUrl(url).build();
    }

    @Bean("putawayRestClient")
    public RestClient putawayRestClient(@Value("${wms.services.putaway-url}") String url) {
        return RestClient.builder().baseUrl(url).build();
    }

    @Bean("orderRestClient")
    public RestClient orderRestClient(@Value("${wms.services.order-url}") String url) {
        return RestClient.builder().baseUrl(url).build();
    }

    @Bean("pickingRestClient")
    public RestClient pickingRestClient(@Value("${wms.services.picking-url}") String url) {
        return RestClient.builder().baseUrl(url).build();
    }

    @Bean("shippingRestClient")
    public RestClient shippingRestClient(@Value("${wms.services.shipping-url}") String url) {
        return RestClient.builder().baseUrl(url).build();
    }
}