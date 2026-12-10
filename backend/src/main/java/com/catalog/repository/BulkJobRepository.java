package com.catalog.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import com.catalog.model.PageParams;
import com.catalog.dto.PageResponse;
import com.catalog.model.ProductFilter;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Repository;
import com.catalog.dto.BulkJobItemResponse;
import com.catalog.dto.BulkJobResponse;
import com.catalog.model.BulkItemOutcome;

@Repository
public class BulkJobRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public BulkJobRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record StoredJob(long id, String status, long attributeId, String requestValuesJson) {
    }

    public record PendingItem(long productId, long expectedVersion) {
    }

    public long insertJob(String selectionMode, String selectionFilterJson, long attributeId, String valuesJson, Instant now) {
        return jdbc.queryForObject("""
                INSERT INTO bulk_job (status, selection_mode, selection_filter, attribute_id, request_values, created_at)
                VALUES ('PENDING', :mode, CAST(:filter AS jsonb), :attributeId, CAST(:values AS jsonb), :now)
                RETURNING id
                """, new MapSqlParameterSource("mode", selectionMode)
                .addValue("filter", selectionFilterJson)
                .addValue("attributeId", attributeId)
                .addValue("values", valuesJson)
                .addValue("now", utc(now)), Long.class);
    }

    /**
     * Snapshots explicit ids with their current versions. Ids that do not exist are kept (version -1) so the job
     * reports them as PRODUCT_NOT_FOUND instead of silently ignoring them.
     */
    public int snapshotIds(long jobId, Collection<Long> productIds) {
        int inserted = jdbc.update("""
                INSERT INTO bulk_job_item (job_id, product_id, expected_version)
                SELECT :jobId, p.id, p.version FROM product p WHERE p.id IN (:ids)
                """, new MapSqlParameterSource("jobId", jobId).addValue("ids", productIds));
        Set<Long> found = new HashSet<>(jdbc.queryForList("SELECT product_id FROM bulk_job_item WHERE job_id = :jobId",
                new MapSqlParameterSource("jobId", jobId), Long.class));
        List<Long> missing = productIds.stream().filter(id -> !found.contains(id)).toList();
        if (!missing.isEmpty()) {
            jdbc.batchUpdate("INSERT INTO bulk_job_item (job_id, product_id, expected_version) VALUES (:jobId, :id, -1)",
                    missing.stream().map(id -> new MapSqlParameterSource("jobId", jobId).addValue("id", id))
                            .toArray(SqlParameterSource[]::new));
        }
        return inserted + missing.size();
    }

    /** Set-based snapshot of a filter selection: a single INSERT ... SELECT, no ids travel through the JVM. */
    public int snapshotFilter(long jobId, ProductFilter filter) {
        ProductFilterSql.Fragment where = ProductFilterSql.where(filter);
        return jdbc.update("INSERT INTO bulk_job_item (job_id, product_id, expected_version) "
                + "SELECT :jobId, p.id, p.version FROM product p" + where.whereClause(),
                where.params().addValue("jobId", jobId));
    }

    public void setTotal(long jobId, int total) {
        jdbc.update("UPDATE bulk_job SET total_count = :total WHERE id = :id",
                new MapSqlParameterSource("total", total).addValue("id", jobId));
    }

    public Optional<BulkJobResponse> findById(long jobId) {
        return jdbc.query("SELECT * FROM bulk_job WHERE id = :id", new MapSqlParameterSource("id", jobId),
                (rs, i) -> mapJob(rs)).stream().findFirst();
    }

    public Optional<StoredJob> findStoredJob(long jobId) {
        return jdbc.query("SELECT id, status, attribute_id, request_values::text AS request_values FROM bulk_job WHERE id = :id",
                new MapSqlParameterSource("id", jobId),
                (rs, i) -> new StoredJob(rs.getLong("id"), rs.getString("status"), rs.getLong("attribute_id"),
                        rs.getString("request_values"))).stream().findFirst();
    }

    /** Atomically claims the oldest pending job (SKIP LOCKED keeps concurrent pollers from colliding). */
    public Optional<Long> claimNextPendingJob(Instant now) {
        return jdbc.query("""
                UPDATE bulk_job SET status = 'RUNNING', started_at = COALESCE(started_at, :now)
                WHERE id = (SELECT id FROM bulk_job WHERE status = 'PENDING' ORDER BY id LIMIT 1 FOR UPDATE SKIP LOCKED)
                RETURNING id
                """, new MapSqlParameterSource("now", utc(now)), (rs, i) -> rs.getLong("id")).stream().findFirst();
    }

    /** Single-instance restart recovery: jobs left RUNNING by a crashed/stopped process are resumed. */
    public int requeueRunningJobs() {
        return jdbc.update("UPDATE bulk_job SET status = 'PENDING' WHERE status = 'RUNNING'", new MapSqlParameterSource());
    }

    public List<PendingItem> findPendingItems(long jobId, int limit) {
        return jdbc.query("""
                SELECT product_id, expected_version FROM bulk_job_item
                WHERE job_id = :jobId AND status = 'PENDING'
                ORDER BY product_id
                LIMIT :limit
                """, new MapSqlParameterSource("jobId", jobId).addValue("limit", limit),
                (rs, i) -> new PendingItem(rs.getLong("product_id"), rs.getLong("expected_version")));
    }

    /** Persists item outcomes and the matching counter increments (same transaction as the product changes). */
    public void recordOutcomes(long jobId, List<BulkItemOutcome> outcomes, Instant now) {
        if (outcomes.isEmpty()) {
            return;
        }
        int[] counts = jdbc.batchUpdate("""
                UPDATE bulk_job_item SET status = :status, error_code = :code, message = :message, processed_at = :now
                WHERE job_id = :jobId AND product_id = :productId AND status = 'PENDING'
                """, outcomes.stream().map(o -> new MapSqlParameterSource("jobId", jobId)
                .addValue("productId", o.productId())
                .addValue("status", o.status().name())
                .addValue("code", o.errorCode())
                .addValue("message", o.message())
                .addValue("now", utc(now))).toArray(SqlParameterSource[]::new));
        for (int count : counts) {
            if (count != 1) {
                throw new IllegalStateException("Bulk item of job " + jobId + " was already processed");
            }
        }
        Map<BulkItemOutcome.Status, Long> byStatus = outcomes.stream()
                .collect(Collectors.groupingBy(BulkItemOutcome::status, Collectors.counting()));
        jdbc.update("""
                UPDATE bulk_job SET processed_count = processed_count + :processed,
                                    updated_count = updated_count + :updated,
                                    skipped_count = skipped_count + :skipped,
                                    failed_count = failed_count + :failed,
                                    conflict_count = conflict_count + :conflicts
                WHERE id = :id
                """, new MapSqlParameterSource("id", jobId)
                .addValue("processed", outcomes.size())
                .addValue("updated", byStatus.getOrDefault(BulkItemOutcome.Status.UPDATED, 0L))
                .addValue("skipped", byStatus.getOrDefault(BulkItemOutcome.Status.SKIPPED, 0L))
                .addValue("failed", byStatus.getOrDefault(BulkItemOutcome.Status.FAILED, 0L))
                .addValue("conflicts", byStatus.getOrDefault(BulkItemOutcome.Status.CONFLICT, 0L)));
    }

    public void markCompleted(long jobId, Instant now) {
        jdbc.update("UPDATE bulk_job SET status = 'COMPLETED', finished_at = :now WHERE id = :id",
                new MapSqlParameterSource("id", jobId).addValue("now", utc(now)));
    }

    public void markFailed(long jobId, String message, Instant now) {
        jdbc.update("UPDATE bulk_job SET status = 'FAILED', error_message = :message, finished_at = :now WHERE id = :id",
                new MapSqlParameterSource("id", jobId).addValue("message", message).addValue("now", utc(now)));
    }

    public PageResponse<BulkJobItemResponse> findItems(long jobId, Collection<String> statuses, PageParams page) {
        MapSqlParameterSource params = new MapSqlParameterSource("jobId", jobId)
                .addValue("limit", page.size())
                .addValue("offset", page.offset());
        String statusFilter = "";
        if (!statuses.isEmpty()) {
            statusFilter = " AND i.status IN (:statuses)";
            params.addValue("statuses", statuses);
        }
        List<BulkJobItemResponse> items = jdbc.query("""
                SELECT i.product_id, p.name, p.ean, i.status, i.error_code, i.message
                FROM bulk_job_item i
                LEFT JOIN product p ON p.id = i.product_id
                WHERE i.job_id = :jobId""" + statusFilter + " ORDER BY i.product_id LIMIT :limit OFFSET :offset",
                params, (rs, i) -> new BulkJobItemResponse(rs.getLong("product_id"), rs.getString("name"),
                        rs.getString("ean"), rs.getString("status"), rs.getString("error_code"), rs.getString("message")));
        Long total = jdbc.queryForObject("SELECT count(*) FROM bulk_job_item i WHERE i.job_id = :jobId" + statusFilter,
                params, Long.class);
        return PageResponse.of(new ArrayList<>(items), page, total == null ? 0 : total);
    }

    private static BulkJobResponse mapJob(ResultSet rs) throws SQLException {
        return new BulkJobResponse(rs.getLong("id"), rs.getString("status"), rs.getLong("attribute_id"),
                rs.getString("selection_mode"), rs.getInt("total_count"), rs.getInt("processed_count"),
                rs.getInt("updated_count"), rs.getInt("skipped_count"), rs.getInt("failed_count"),
                rs.getInt("conflict_count"), rs.getString("error_message"), instant(rs, "created_at"),
                instant(rs, "started_at"), instant(rs, "finished_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
