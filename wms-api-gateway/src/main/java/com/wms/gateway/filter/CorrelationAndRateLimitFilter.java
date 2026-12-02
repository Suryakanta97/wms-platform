package com.wms.gateway.filter;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class CorrelationAndRateLimitFilter implements GlobalFilter, Ordered {

    private static final int MAX_REQUESTS_PER_SECOND_PER_TENANT = 300;
    private final ConcurrentHashMap<String, TenantRateWindow> rateWindows = new ConcurrentHashMap<>();

    @Override
    public int getOrder() {
        return -20; // Runs before JwtSecurityContextFilter
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String existingCorrId = exchange.getRequest().getHeaders().getFirst("X-Correlation-Id");
        String correlationId = (existingCorrId != null && !existingCorrId.isBlank())
                ? existingCorrId.trim()
                : "CORR-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase();

        String tenantId = exchange.getRequest().getHeaders().getFirst("X-Tenant-Id");
        String rateKey = (tenantId != null && !tenantId.isBlank()) ? tenantId.trim().toUpperCase() : "GLOBAL_ANON";

        if (!tryConsumeToken(rateKey)) {
            exchange.getResponse().setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
            exchange.getResponse().getHeaders().add("X-Correlation-Id", correlationId);
            exchange.getResponse().getHeaders().add("Retry-After", "1");
            return exchange.getResponse().setComplete();
        }

        ServerHttpRequest mutatedRequest = exchange.getRequest().mutate()
                .header("X-Correlation-Id", correlationId)
                .build();

        exchange.getResponse().getHeaders().add("X-Correlation-Id", correlationId);
        return chain.filter(exchange.mutate().request(mutatedRequest).build());
    }

    private boolean tryConsumeToken(String tenantKey) {
        long currentEpochSec = Instant.now().getEpochSecond();
        TenantRateWindow window = rateWindows.compute(tenantKey, (k, existing) -> {
            if (existing == null || existing.epochSecond != currentEpochSec) {
                return new TenantRateWindow(currentEpochSec);
            }
            return existing;
        });
        return window.counter.incrementAndGet() <= MAX_REQUESTS_PER_SECOND_PER_TENANT;
    }

    private static final class TenantRateWindow {
        final long epochSecond;
        final AtomicInteger counter = new AtomicInteger(0);

        TenantRateWindow(long epochSecond) {
            this.epochSecond = epochSecond;
        }
    }
}