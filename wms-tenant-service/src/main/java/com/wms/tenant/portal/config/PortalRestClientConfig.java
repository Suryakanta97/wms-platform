package com.wms.tenant.portal.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class PortalRestClientConfig {

    @Bean("portalInventoryClient")
    public RestClient portalInventoryClient(
            @Value("${wms.services.inventory-url:http://localhost:8085}") String url) {
        return RestClient.builder().baseUrl(url).build();
    }

    @Bean("portalOrderClient")
    public RestClient portalOrderClient(
            @Value("${wms.services.order-url:http://localhost:8087}") String url) {
        return RestClient.builder().baseUrl(url).build();
    }

    @Bean("portalShippingClient")
    public RestClient portalShippingClient(
            @Value("${wms.services.shipping-url:http://localhost:8089}") String url) {
        return RestClient.builder().baseUrl(url).build();
    }

    @Bean("portalAnalyticsClient")
    public RestClient portalAnalyticsClient(
            @Value("${wms.services.analytics-url:http://localhost:8090}") String url) {
        return RestClient.builder().baseUrl(url).build();
    }

    @Bean("webhookOutboundRestClient")
    public RestClient webhookOutboundRestClient() {
        return RestClient.builder().build();
    }
}