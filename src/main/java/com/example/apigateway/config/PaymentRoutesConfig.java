package com.example.apigateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.*;

@Configuration
public class PaymentRoutesConfig {
    @Bean
    public RouteLocator paymentRoutes(RouteLocatorBuilder builder,
            @Value("${PAYMENT_SERVICE_URL:http://localhost:8084}") String paymentUrl) {
        return builder.routes().route("payment-service", route -> route
                .path("/api/v1/payments", "/api/v1/payments/**").uri(paymentUrl)).build();
    }
}
