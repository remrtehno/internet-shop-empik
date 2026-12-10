package com.catalog.model;

/** Result of processing one bulk item; persisted in {@code bulk_job_item}. */
public record BulkItemOutcome(long productId, Status status, String errorCode, String message) {

    public enum Status { UPDATED, SKIPPED, FAILED, CONFLICT }

    public static BulkItemOutcome updated(long productId) {
        return new BulkItemOutcome(productId, Status.UPDATED, null, null);
    }

    public static BulkItemOutcome skipped(long productId, String code, String message) {
        return new BulkItemOutcome(productId, Status.SKIPPED, code, message);
    }

    public static BulkItemOutcome failed(long productId, String code, String message) {
        return new BulkItemOutcome(productId, Status.FAILED, code, message);
    }

    public static BulkItemOutcome conflict(long productId, String message) {
        return new BulkItemOutcome(productId, Status.CONFLICT, "VERSION_CONFLICT", message);
    }
}
