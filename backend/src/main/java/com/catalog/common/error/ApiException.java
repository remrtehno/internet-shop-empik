package com.catalog.common.error;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;

/**
 * Base class for expected, client-facing failures. The handler turns it into a ProblemDetail with a
 * stable machine-readable {@code code}. Messages must never contain SQL or internal details.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final String title;
    private final List<FieldViolation> violations;
    private final Map<String, Object> properties = new LinkedHashMap<>();

    public ApiException(HttpStatus status, String code, String title, String message) {
        this(status, code, title, message, List.of());
    }

    public ApiException(HttpStatus status, String code, String title, String message, List<FieldViolation> violations) {
        super(message);
        this.status = status;
        this.code = code;
        this.title = title;
        this.violations = List.copyOf(violations);
    }

    public static ApiException notFound(String code, String message) {
        return new ApiException(HttpStatus.NOT_FOUND, code, "Resource not found", message);
    }

    public static ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, "Conflict", message);
    }

    public static ApiException badRequest(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", "Invalid request parameter", message);
    }

    public static ApiException validation(List<FieldViolation> violations) {
        String message = violations.size() == 1
                ? violations.getFirst().message()
                : violations.size() + " validation problems";
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "VALIDATION_FAILED", "Validation failed", message, violations);
    }

    public static ApiException versionConflict(long expected, Long current) {
        ApiException e = conflict("VERSION_CONFLICT",
                "The product was modified by someone else (you edited version " + expected
                        + (current != null ? ", current version is " + current : "") + "). Reload to see the latest state.");
        if (current != null) {
            e.with("currentVersion", current);
        }
        return e;
    }

    public ApiException with(String key, Object value) {
        properties.put(key, value);
        return this;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public String title() {
        return title;
    }

    public List<FieldViolation> violations() {
        return violations;
    }

    public Map<String, Object> properties() {
        return properties;
    }
}
