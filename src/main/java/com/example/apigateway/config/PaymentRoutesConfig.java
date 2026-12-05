package com.example.apigateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.*;

@Configuration
public class PaymentRoutesConfig {
    @Bean
    public RouteLocator paymentRoutes(RouteLocatorBuilder builder,
            @Value("${gateway.services.payment-url}") String paymentUrl) {
        return builder.routes().route("payment-service", route -> route
                .path("/api/payments", "/api/payments/**").filters(f -> f.removeRequestHeader("X-Registration-Key")).uri(paymentUrl)).build();
    }
}
