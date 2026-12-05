package com.example.apigateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class GatewayRoutesConfig {
    @Bean
    public RouteLocator gatewayRoutes(RouteLocatorBuilder builder,
            @Value("${gateway.services.user-url}") String userUrl,
            @Value("${gateway.services.auth-url}") String authUrl) {
        return builder.routes()
                .route("auth-public", r -> r.path("/api/auth/login", "/api/auth/refresh")
                        .filters(f -> f.removeRequestHeader("Authorization")
                                .removeRequestHeader("X-Registration-Key"))
                        .uri(authUrl))
                .route("auth-validate", r -> r.path("/api/auth/validate")
                        .filters(f -> f.removeRequestHeader("X-Registration-Key")).uri(authUrl))
                .route("user-service", r -> r.path("/api/users", "/api/users/**", "/api/cards", "/api/cards/**")
                        .filters(f -> f.removeRequestHeader("X-Registration-Key")).uri(userUrl))
                .build();
    }
}
