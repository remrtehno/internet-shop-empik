package com.catalog.bulk;

/** Result of processing one bulk item; persisted in {@code bulk_job_item}. */
record BulkItemOutcome(long productId, Status status, String errorCode, String message) {

    enum Status { UPDATED, SKIPPED, FAILED, CONFLICT }

    static BulkItemOutcome updated(long productId) {
        return new BulkItemOutcome(productId, Status.UPDATED, null, null);
    }

    static BulkItemOutcome skipped(long productId, String code, String message) {
        return new BulkItemOutcome(productId, Status.SKIPPED, code, message);
    }

    static BulkItemOutcome failed(long productId, String code, String message) {
        return new BulkItemOutcome(productId, Status.FAILED, code, message);
    }

    static BulkItemOutcome conflict(long productId, String message) {
        return new BulkItemOutcome(productId, Status.CONFLICT, "VERSION_CONFLICT", message);
    }
}
