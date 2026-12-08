package com.catalog.common.paging;

import java.util.List;
import java.util.function.Function;

/** Page envelope for offset-paginated list endpoints. */
public record PageResponse<T>(List<T> items, int page, int size, long totalElements, int totalPages) {

    public static <T> PageResponse<T> of(List<T> items, PageParams params, long totalElements) {
        int totalPages = (int) ((totalElements + params.size() - 1) / params.size());
        return new PageResponse<>(items, params.page(), params.size(), totalElements, totalPages);
    }

    public <R> PageResponse<R> map(Function<T, R> mapper) {
        return new PageResponse<>(items.stream().map(mapper).toList(), page, size, totalElements, totalPages);
    }
}
