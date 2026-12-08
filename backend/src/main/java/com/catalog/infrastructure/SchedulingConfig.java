package com.catalog.infrastructure;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Scheduling (the bulk worker) is switched off for tests and for one-off generator runs. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "catalog.bulk.worker-enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
