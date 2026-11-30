package com.wms.gateway.config;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import reactor.core.publisher.Mono;

@Configuration
public class RateLimiterConfig {

    /**
     * Per-tenant Redis rate limiting key resolver.
     * Prefers the signed JWT tenant_id claim, falling back to X-Tenant-Id (dev mode) or client IP.
     */
    @Bean("tenantKeyResolver")
    public KeyResolver tenantKeyResolver() {
        return exchange -> exchange.getPrincipal()
                .filter(JwtAuthenticationToken.class::isInstance)
                .cast(JwtAuthenticationToken.class)
                .map(jwt -> jwt.getToken().getClaimAsString("tenant_id"))
                .filter(tenantId -> tenantId != null && !tenantId.isBlank())
                .switchIfEmpty(Mono.defer(() -> {
                    String headerTenant = exchange.getRequest().getHeaders().getFirst("X-Tenant-Id");
                    if (headerTenant != null && !headerTenant.isBlank()) {
                        return Mono.just(headerTenant);
                    }
                    String remoteAddr = exchange.getRequest().getRemoteAddress() != null
                            ? exchange.getRequest().getRemoteAddress().getAddress().getHostAddress()
                            : "anonymous";
                    return Mono.just("ip:" + remoteAddr);
                }));
    }
}
