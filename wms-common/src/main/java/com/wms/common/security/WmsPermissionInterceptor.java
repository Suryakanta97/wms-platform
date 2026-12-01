package com.wms.common.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

public class WmsPermissionInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }

        RequireWmsPermission annotation = handlerMethod.getMethodAnnotation(RequireWmsPermission.class);
        if (annotation == null) {
            annotation = handlerMethod.getBeanType().getAnnotation(RequireWmsPermission.class);
        }
        if (annotation == null) {
            return true;
        }

        String permissionsHeader = request.getHeader("X-User-Permissions");
        // Enforce when gateway/client passes authenticated user permissions
        if (permissionsHeader == null || permissionsHeader.isBlank()) {
            return true;
        }

        Set<String> granted = Arrays.stream(permissionsHeader.split(","))
                .map(String::trim)
                .map(String::toUpperCase)
                .collect(Collectors.toSet());

        String required = annotation.value().trim().toUpperCase();
        if (granted.contains("*") || granted.contains(required)) {
            return true;
        }

        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/json");
        response.getWriter().write("{\"success\":false,\"message\":\"RBAC Forbidden: missing permission " + required + "\"}");
        return false;
    }
}