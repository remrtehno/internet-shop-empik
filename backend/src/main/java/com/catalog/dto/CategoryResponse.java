package com.catalog.dto;

public record CategoryResponse(long id, String name, Long parentId, String path, int depth) {
}
