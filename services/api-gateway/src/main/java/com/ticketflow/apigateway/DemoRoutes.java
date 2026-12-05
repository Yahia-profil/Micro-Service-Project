package com.ticketflow.apigateway;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "ticketflow.gateway.demo-routes.enabled", havingValue = "true")
class DemoRoutes {
    @Bean
    RouteLocator demoServiceRoutes(RouteLocatorBuilder routes) {
        return routes.routes()
                .route("payment-service", route -> route.path("/api/payments", "/api/payments/**")
                        .uri("lb://payment-service"))
                .route("audit-service", route -> route.path("/api/audit")
                        .uri("lb://audit-service"))
                .route("pricing-service", route -> route.path("/api/pricing/**")
                        .uri("lb://pricing-service"))
                .route("ai-assistant-service", route -> route.path("/api/assistant/**")
                        .uri("lb://ai-assistant-service"))
                .route("notification-service", route -> route.path("/api/notifications", "/api/notifications/**")
                        .uri("lb://notification-service"))
                .route("waitlist-service", route -> route.path("/api/waitlist", "/api/waitlist/**")
                        .uri("lb://waitlist-service"))
                .route("invoice-service", route -> route.path("/api/invoices", "/api/invoices/**")
                        .uri("lb://invoice-service"))
                .route("reporting-service", route -> route.path("/api/reports/**")
                        .uri("lb://reporting-service"))
                .build();
    }
}
