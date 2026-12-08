package com.catalog.infrastructure.generator;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param mode {@code if-empty}: generate only when the catalog has no categories and no products (safe default used
 *             by Docker Compose); {@code reset}: truncate every catalog table first (explicit, destructive)
 */
@ConfigurationProperties(prefix = "catalog.generator")
public record GeneratorProperties(boolean enabled, String profile, String mode, long seed, boolean exitAfterRun) {
}
