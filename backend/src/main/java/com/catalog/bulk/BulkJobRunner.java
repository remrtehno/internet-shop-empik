package com.catalog.bulk;

import java.time.Clock;
import java.util.List;
import java.util.Optional;

import com.catalog.attribute.AttributeDefinition;
import com.catalog.attribute.AttributeRepository;
import com.catalog.product.domain.AttributeValueParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Claims pending jobs and drives them batch by batch. Progress is durable: every batch commits its item outcomes and
 * counters together with the product changes, so a restarted process resumes exactly at the remaining PENDING items.
 */
@Component
public class BulkJobRunner {

    private static final Logger log = LoggerFactory.getLogger(BulkJobRunner.class);

    private final BulkJobRepository jobs;
    private final BulkBatchProcessor processor;
    private final AttributeRepository attributes;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final int batchSize;

    public BulkJobRunner(BulkJobRepository jobs, BulkBatchProcessor processor, AttributeRepository attributes,
                         ObjectMapper objectMapper, Clock clock,
                         @Value("${catalog.bulk.batch-size:250}") int batchSize) {
        this.jobs = jobs;
        this.processor = processor;
        this.attributes = attributes;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.batchSize = batchSize;
    }

    /** Processes pending jobs one after another until none is left. */
    public void runPendingJobs() {
        while (runNextJob()) {
            // keep draining the queue
        }
    }

    /** @return {@code true} if a job was claimed (whatever its outcome) */
    public boolean runNextJob() {
        Optional<Long> claimed = jobs.claimNextPendingJob(clock.instant());
        if (claimed.isEmpty()) {
            return false;
        }
        long jobId = claimed.get();
        try {
            BulkJobRepository.StoredJob job = jobs.findStoredJob(jobId).orElseThrow();
            AttributeDefinition attribute = attributes.findById(job.attributeId()).orElseThrow();
            List<Object> raw = objectMapper.readValue(job.requestValuesJson(), new TypeReference<List<Object>>() {
            });
            AttributeValueParser.Result parsed = AttributeValueParser.parse(attribute, raw, "values");
            if (!parsed.isValid()) {
                throw new IllegalStateException("Stored bulk values are invalid for attribute " + attribute.id());
            }
            BulkBatchProcessor.JobContext context = new BulkBatchProcessor.JobContext(jobId, attribute, parsed.values());
            log.info("Bulk job {} started (attribute {}, {} values)", jobId, attribute.code(), parsed.values().size());
            List<BulkJobRepository.PendingItem> batch;
            while (!(batch = jobs.findPendingItems(jobId, batchSize)).isEmpty()) {
                processor.process(context, batch);
            }
            jobs.markCompleted(jobId, clock.instant());
            log.info("Bulk job {} completed", jobId);
        } catch (RuntimeException e) {
            log.error("Bulk job {} failed", jobId, e);
            jobs.markFailed(jobId, "Job aborted by an unexpected error; already processed products keep their results.",
                    clock.instant());
        }
        return true;
    }
}
