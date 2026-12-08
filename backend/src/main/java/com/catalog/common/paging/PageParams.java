package com.catalog.common.paging;

import com.catalog.common.error.ApiException;

/** Validated, bounded offset pagination parameters. */
public record PageParams(int page, int size) {

    /** Deep offsets get progressively slower; the UI never needs more than this. */
    public static final int MAX_PAGE = 10_000;

    public static PageParams of(Integer page, Integer size, int defaultSize, int maxSize) {
        int p = page == null ? 0 : page;
        int s = size == null ? defaultSize : size;
        if (p < 0 || p > MAX_PAGE) {
            throw ApiException.badRequest("page must be between 0 and " + MAX_PAGE);
        }
        if (s < 1 || s > maxSize) {
            throw ApiException.badRequest("size must be between 1 and " + maxSize);
        }
        return new PageParams(p, s);
    }

    public long offset() {
        return (long) page * size;
    }
}
