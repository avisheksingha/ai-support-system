package com.aisupport.routing.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import com.aisupport.common.enums.TicketPriority;

import lombok.Data;

@Data
@Configuration
@ConfigurationProperties(prefix = "routing.fallback")
public class RoutingFallbackProperties {

    private String team = "general-support";
    private TicketPriority priority = TicketPriority.MEDIUM;
    private Integer slaHours = 24;
}
