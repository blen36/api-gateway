package com.example.apigateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OrderRoutesConfig {

    @Bean
    public RouteLocator orderRoutes(
            RouteLocatorBuilder builder,
            @Value("${gateway.services.order-url}") String orderUrl
    ) {
        return builder.routes()
                .route("order-service", route -> route
                        .path(
                                "/api/orders",
                                "/api/orders/**",
                                "/api/items",
                                "/api/items/**"
                        )
                        .filters(f -> f.removeRequestHeader("X-Registration-Key"))
                        .uri(orderUrl))
                .build();
    }
}