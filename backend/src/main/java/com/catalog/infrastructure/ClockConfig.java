package com.catalog.infrastructure;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class ClockConfig {

    /** Single time source for all write paths (UTC). */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
