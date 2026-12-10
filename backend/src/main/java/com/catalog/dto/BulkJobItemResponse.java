package com.catalog.dto;

public record BulkJobItemResponse(long productId, String productName, String ean, String status, String errorCode,
                                  String message) {
}
