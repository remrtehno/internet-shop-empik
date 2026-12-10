package com.catalog.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import com.catalog.repository.BulkJobRepository;

/**
 * Bounded background worker: a single scheduler thread polls the database for PENDING jobs and processes them
 * sequentially. Jobs are durable rows, not in-memory tasks; see {@link BulkJobRunner} for resume semantics.
 *
 * <p>Restart recovery assumes a single backend instance: jobs found RUNNING at startup were interrupted by the
 * previous process and are re-queued. Multiple instances would need a lease/heartbeat column instead. Recovery runs
 * once all singletons exist, before the context is refreshed and therefore before the first scheduled poll, so it can
 * never re-queue a job this process is already running.
 */
@Component
@ConditionalOnProperty(name = "catalog.bulk.worker-enabled", havingValue = "true", matchIfMissing = true)
public class BulkJobWorker implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(BulkJobWorker.class);

    private final BulkJobRunner runner;
    private final BulkJobRepository jobs;

    public BulkJobWorker(BulkJobRunner runner, BulkJobRepository jobs) {
        this.runner = runner;
        this.jobs = jobs;
    }

    @Override
    public void afterSingletonsInstantiated() {
        int requeued = jobs.requeueRunningJobs();
        if (requeued > 0) {
            log.warn("Re-queued {} bulk job(s) interrupted by a previous shutdown", requeued);
        }
    }

    @Scheduled(fixedDelayString = "${catalog.bulk.poll-interval-ms:1000}", initialDelayString = "${catalog.bulk.poll-interval-ms:1000}")
    public void poll() {
        runner.runPendingJobs();
    }
}
