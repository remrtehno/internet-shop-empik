package com.catalog.infrastructure.generator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Runs the generator on startup when {@code catalog.generator.enabled=true}. In the default {@code if-empty} mode an
 * existing catalog is never touched, so restarting the stack does not regenerate or duplicate data.
 */
@Component
@ConditionalOnProperty(prefix = "catalog.generator", name = "enabled", havingValue = "true")
class DataGeneratorRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataGeneratorRunner.class);

    private final CatalogDataGenerator generator;
    private final GeneratorProperties properties;
    private final ApplicationContext context;

    DataGeneratorRunner(CatalogDataGenerator generator, GeneratorProperties properties, ApplicationContext context) {
        this.generator = generator;
        this.properties = properties;
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments args) {
        DatasetProfile profile = DatasetProfile.valueOf(properties.profile().trim().toUpperCase(Locale.ROOT));
        String mode = properties.mode().trim().toLowerCase(Locale.ROOT);
        switch (mode) {
            case "reset" -> {
                log.warn("Generator mode 'reset': truncating all catalog tables");
                generator.truncateCatalog();
                generate(profile);
            }
            case "if-empty" -> {
                if (generator.catalogIsEmpty()) {
                    generate(profile);
                } else {
                    log.info("Catalog already contains data; skipping generation (use mode 'reset' to regenerate)");
                }
            }
            default -> throw new IllegalArgumentException("Unknown catalog.generator.mode '" + properties.mode()
                    + "' (expected 'if-empty' or 'reset')");
        }
        if (properties.exitAfterRun()) {
            System.exit(SpringApplication.exit(context, () -> 0));
        }
    }

    private void generate(DatasetProfile profile) {
        log.info("Generating '{}' dataset with seed {}", profile, properties.seed());
        CatalogDataGenerator.Report report = generator.generate(profile, properties.seed());
        log.info("Dataset generated in {} ms: {} categories, {} attributes, {} dictionary values, {} products "
                        + "({} ACTIVE), {} attribute values, {} invariant violations",
                report.millis(), report.categories(), report.attributes(), report.dictionaryValues(),
                report.products(), report.activeProducts(), report.values(), report.invariantViolations());
    }
}
