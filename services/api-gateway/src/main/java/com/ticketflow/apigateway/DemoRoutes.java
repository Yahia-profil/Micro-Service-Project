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
    RouteLocator paymentAndAuditRoutes(RouteLocatorBuilder routes) {
        return routes.routes()
                .route("payment-service", route -> route.path("/api/payments", "/api/payments/**")
                        .uri("lb://payment-service"))
                .route("audit-service", route -> route.path("/api/audit")
                        .uri("lb://audit-service"))
                .build();
    }
}
