package com.ticketflow.apigateway;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnExpression("'${ticketflow.admission.profile:}' == 'secured' || "
        + "('${ticketflow.admission.profile:}' == 'local' && ${ticketflow.gateway.demo-routes.enabled:false})")
class AdmissionRoutes {
    @Bean
    RouteLocator securedAdmissionRouteLocator(RouteLocatorBuilder routes) {
        return routes.routes()
                .route("ticket-service", route -> route.path("/api/tickets/**").uri("lb://ticket-service"))
                .route("checkin-service", route -> route.path("/api/checkins", "/api/checkins/**")
                        .uri("lb://checkin-service"))
                .build();
    }
}
