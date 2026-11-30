package com.wms.gateway.filter;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Extracts signed tenant_id and warehouse_id claims from the OAuth2 JWT and injects
 * trusted X-Tenant-Id, X-Warehouse-Id, and X-Correlation-Id headers for downstream microservices.
 */
@Slf4j
@Component
public class TenantJwtPropagationFilter implements GlobalFilter, Ordered {

    public static final String TENANT_HEADER = "X-Tenant-Id";
    public static final String WAREHOUSE_HEADER = "X-Warehouse-Id";
    public static final String CORRELATION_HEADER = "X-Correlation-Id";

    @Value("${wms.gateway.security.enabled:false}")
    private boolean securityEnabled;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getURI().getPath();
        if (path.startsWith("/actuator")) {
            return chain.filter(exchange);
        }

        String correlationId = exchange.getRequest().getHeaders().getFirst(CORRELATION_HEADER);
        if (correlationId == null || correlationId.isBlank()) {
            correlationId = UUID.randomUUID().toString();
        }
        final String finalCorrelationId = correlationId;

        if (!securityEnabled) {
            String headerTenant = exchange.getRequest().getHeaders().getFirst(TENANT_HEADER);
            if (headerTenant == null || headerTenant.isBlank()) {
                exchange.getResponse().setStatusCode(HttpStatus.BAD_REQUEST);
                return exchange.getResponse().setComplete();
            }
            ServerHttpRequest mutated = exchange.getRequest().mutate()
                    .header(CORRELATION_HEADER, finalCorrelationId)
                    .build();
            return chain.filter(exchange.mutate().request(mutated).build());
        }

        return exchange.getPrincipal()
                .filter(JwtAuthenticationToken.class::isInstance)
                .cast(JwtAuthenticationToken.class)
                .flatMap(jwtAuth -> {
                    String tenantId = jwtAuth.getToken().getClaimAsString("tenant_id");
                    String warehouseId = jwtAuth.getToken().getClaimAsString("warehouse_id");
                    if (tenantId == null || tenantId.isBlank()) {
                        log.warn("Rejected JWT missing mandatory tenant_id claim");
                        exchange.getResponse().setStatusCode(HttpStatus.FORBIDDEN);
                        return exchange.getResponse().setComplete();
                    }
                    // Strip any client-spoofed tenant headers and inject verified claims
                    ServerHttpRequest.Builder reqBuilder = exchange.getRequest().mutate()
                            .headers(h -> {
                                h.remove(TENANT_HEADER);
                                h.remove(WAREHOUSE_HEADER);
                            })
                            .header(TENANT_HEADER, tenantId)
                            .header(CORRELATION_HEADER, finalCorrelationId);

                    if (warehouseId != null && !warehouseId.isBlank()) {
                        reqBuilder.header(WAREHOUSE_HEADER, warehouseId);
                    }
                    return chain.filter(exchange.mutate().request(reqBuilder.build()).build());
                })
                .switchIfEmpty(Mono.defer(() -> {
                    exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
                    return exchange.getResponse().setComplete();
                }));
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }
}
