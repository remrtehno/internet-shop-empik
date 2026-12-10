package com.catalog.controller;

import java.time.Instant;
import java.util.List;

import com.catalog.exception.ApiException;
import com.catalog.exception.FieldViolation;
import com.catalog.exception.GlobalExceptionHandler;
import com.catalog.exception.ViolationCodes;
import com.catalog.model.PageParams;
import com.catalog.dto.PageResponse;
import com.catalog.dto.DictionaryValueResponse;
import com.catalog.model.Completeness;
import com.catalog.model.ProductStatus;
import com.catalog.model.ProductFilter;
import com.catalog.model.ProductSort;
import com.catalog.service.ProductCommandService;
import com.catalog.service.ProductQueryService;
import com.catalog.dto.ProductDetailsResponse.AttributeValuesResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import com.catalog.dto.ProductDetailsResponse;
import com.catalog.dto.ProductListItem;
import com.catalog.dto.ProductRequest;

@WebMvcTest(ProductController.class)
@Import(GlobalExceptionHandler.class)
class ProductControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ProductQueryService queries;

    @MockitoBean
    ProductCommandService commands;

    private static final Instant TIMESTAMP = Instant.parse("2026-12-08T21:35:31.735123Z");

    @Test
    void listBindsQueryParametersAndSerializesPageResponse() throws Exception {
        ProductListItem item = new ProductListItem(15L, "Sherlock Holmes", "9780140439076", 7L,
                "Books / Crime", ProductStatus.ACTIVE, new Completeness(3, 3), TIMESTAMP);
        ProductFilter expectedFilter = new ProductFilter("sherlock", 7L, ProductStatus.ACTIVE, 2L, 101L);
        ProductSort expectedSort = ProductSort.parse("name,asc");
        PageParams expectedPage = PageParams.of(1, 10, 25, 100);
        when(queries.list(expectedFilter, expectedSort, expectedPage))
                .thenReturn(PageResponse.of(List.of(item), expectedPage, 15L));

        mvc.perform(get("/api/products")
                        .param("search", "  sherlock ")
                        .param("categoryId", "7")
                        .param("status", "ACTIVE")
                        .param("attributeId", "2")
                        .param("dictionaryValueId", "101")
                        .param("sort", "name,asc")
                        .param("page", "1")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.items[0].id").value(15))
                .andExpect(jsonPath("$.items[0].name").value("Sherlock Holmes"))
                .andExpect(jsonPath("$.items[0].ean").value("9780140439076"))
                .andExpect(jsonPath("$.items[0].categoryPath").value("Books / Crime"))
                .andExpect(jsonPath("$.items[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.items[0].completeness.filled").value(3))
                .andExpect(jsonPath("$.items[0].completeness.total").value(3))
                .andExpect(jsonPath("$.items[0].updatedAt").value(TIMESTAMP.toString()))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(15))
                .andExpect(jsonPath("$.totalPages").value(2));

        verify(queries).list(expectedFilter, expectedSort, expectedPage);
    }

    @Test
    void listUsesDefaultSortAndPaginationWhenOmitted() throws Exception {
        PageParams defaultPage = PageParams.of(null, null, 25, 100);
        when(queries.list(ProductFilter.none(), ProductSort.DEFAULT, defaultPage))
                .thenReturn(PageResponse.of(List.of(), defaultPage, 0L));

        mvc.perform(get("/api/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(25))
                .andExpect(jsonPath("$.totalElements").value(0));

        verify(queries).list(ProductFilter.none(), ProductSort.DEFAULT, defaultPage);
    }

    @Test
    void listRejectsInvalidFilterSortPagingAndStatusParameters() throws Exception {
        mvc.perform(get("/api/products").param("attributeId", "2"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));

        mvc.perform(get("/api/products").param("sort", "unknown,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));

        mvc.perform(get("/api/products").param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));

        mvc.perform(get("/api/products").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));

        mvc.perform(get("/api/products").param("status", "PUBLISHED"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));

        verifyNoInteractions(queries);
    }

    @Test
    void getReturnsProductDetailsWithTypedAttributesAndDictionaryLabels() throws Exception {
        when(queries.get(15L)).thenReturn(sampleDetails(15L, 4L));

        mvc.perform(get("/api/products/{id}", 15L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(15))
                .andExpect(jsonPath("$.version").value(4))
                .andExpect(jsonPath("$.attributes[0].attributeId").value(1))
                .andExpect(jsonPath("$.attributes[0].values[0]").value("Arthur Conan Doyle"))
                .andExpect(jsonPath("$.attributes[0].dictionaryValues").doesNotExist())
                .andExpect(jsonPath("$.attributes[1].attributeId").value(2))
                .andExpect(jsonPath("$.attributes[1].values[0]").value(101))
                .andExpect(jsonPath("$.attributes[1].dictionaryValues[0].value").value("Penguin"));
    }

    @Test
    void getReturns404WhenProductDoesNotExistAnd400OnNonNumericId() throws Exception {
        when(queries.get(999L)).thenThrow(ApiException.notFound("PRODUCT_NOT_FOUND", "Product 999 does not exist"));

        mvc.perform(get("/api/products/{id}", 999L))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"));

        mvc.perform(get("/api/products/not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    @Test
    void createDeserializesRequestAndReturns201WithLocationHeader() throws Exception {
        when(commands.create(any(ProductRequest.class))).thenReturn(sampleDetails(42L, 0L));

        mvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Sherlock Holmes",
                                  "ean": "9780140439076",
                                  "categoryId": 7,
                                  "status": "ACTIVE",
                                  "attributes": [
                                    { "attributeId": 1, "values": ["Arthur Conan Doyle"] },
                                    { "attributeId": 2, "values": [101] }
                                  ]
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/products/42"))
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.version").value(0));

        verify(commands).create(eq(new ProductRequest("Sherlock Holmes", "9780140439076", 7L, ProductStatus.ACTIVE,
                null, List.of(
                        new ProductRequest.AttributeValuesRequest(1L, List.of("Arthur Conan Doyle")),
                        new ProductRequest.AttributeValuesRequest(2L, List.of(101))))));
    }

    @Test
    void createMapsValidationErrorsDuplicateEanAndMalformedJson() throws Exception {
        when(commands.create(any()))
                .thenThrow(ApiException.validation(List.of(
                        FieldViolation.forAttribute("attributes", 3L, ViolationCodes.REQUIRED_ATTRIBUTE_MISSING,
                                "'Pages' is required for ACTIVE products"))))
                .thenThrow(new ApiException(HttpStatus.CONFLICT, "EAN_ALREADY_EXISTS",
                        "Conflict", "A product with this EAN already exists"))
                .thenThrow(new DataIntegrityViolationException(
                        "duplicate key value violates unique constraint \"uq_product_ean\""));

        mvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Book","ean":"9780140439076","categoryId":7,"status":"ACTIVE","attributes":[]}
                                """))
                .andExpect(status().isUnprocessableContent())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("attributes"))
                .andExpect(jsonPath("$.errors[0].attributeId").value(3))
                .andExpect(jsonPath("$.errors[0].code").value("REQUIRED_ATTRIBUTE_MISSING"));

        mvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Book","ean":"9780140439076","categoryId":7,"status":"DRAFT","attributes":[]}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EAN_ALREADY_EXISTS"));

        mvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Book","ean":"9780140439076","categoryId":7,"status":"DRAFT","attributes":[]}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EAN_ALREADY_EXISTS"));

        mvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void updateReturns200AndMapsVersionConflictsAndNotFound() throws Exception {
        String body = """
                {"name":"Sherlock Holmes","ean":"9780140439076","categoryId":7,"status":"ACTIVE","version":4,"attributes":[]}
                """;
        when(commands.update(eq(15L), any())).thenReturn(sampleDetails(15L, 5L));

        mvc.perform(put("/api/products/{id}", 15L).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(5));

        when(commands.update(eq(15L), any())).thenThrow(ApiException.versionConflict(4L, 6L));
        mvc.perform(put("/api/products/{id}", 15L).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"))
                .andExpect(jsonPath("$.currentVersion").value(6));

        when(commands.update(eq(15L), any())).thenThrow(new OptimisticLockingFailureException("stale"));
        mvc.perform(put("/api/products/{id}", 15L).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));

        when(commands.update(eq(999L), any()))
                .thenThrow(ApiException.notFound("PRODUCT_NOT_FOUND", "Product 999 does not exist"));
        mvc.perform(put("/api/products/{id}", 999L).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"));
    }

    private static ProductDetailsResponse sampleDetails(long id, long version) {
        return new ProductDetailsResponse(id, "Sherlock Holmes", "9780140439076", 7L, "Books / Crime",
                ProductStatus.ACTIVE, version, TIMESTAMP, TIMESTAMP, new Completeness(2, 2), List.of(
                        new AttributeValuesResponse(1L, List.of("Arthur Conan Doyle"), null),
                        new AttributeValuesResponse(2L, List.of(101L),
                                List.of(new DictionaryValueResponse(101L, "Penguin")))));
    }
}
