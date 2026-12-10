package com.catalog.controller;

import java.time.Instant;
import java.util.List;

import com.catalog.dto.BulkJobRequest.Selection;
import com.catalog.dto.BulkJobRequest.SelectionMode;
import com.catalog.exception.ApiException;
import com.catalog.exception.FieldViolation;
import com.catalog.exception.GlobalExceptionHandler;
import com.catalog.exception.ViolationCodes;
import com.catalog.model.PageParams;
import com.catalog.dto.PageResponse;
import com.catalog.model.ProductStatus;
import com.catalog.model.ProductFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import com.catalog.dto.BulkJobItemResponse;
import com.catalog.dto.BulkJobRequest;
import com.catalog.dto.BulkJobResponse;
import com.catalog.service.BulkJobService;

@WebMvcTest(BulkJobController.class)
@Import(GlobalExceptionHandler.class)
class BulkJobControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    BulkJobService bulkJobs;

    private static final Instant CREATED = Instant.parse("2026-12-08T21:35:31Z");

    @Test
    void createAcceptsIdsAndFilterSelectionsAndReturns202WithLocation() throws Exception {
        BulkJobResponse pending = new BulkJobResponse(9L, "PENDING", 2L, "IDS", 2, 0, 0, 0, 0, 0, null,
                CREATED, null, null);
        when(bulkJobs.create(any(BulkJobRequest.class))).thenReturn(pending);

        mvc.perform(post("/api/bulk-jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "selection": { "mode": "IDS", "productIds": [1001, 1002] },
                                  "attributeId": 2,
                                  "values": [101]
                                }
                                """))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", "/api/bulk-jobs/9"))
                .andExpect(jsonPath("$.id").value(9))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.selectionMode").value("IDS"))
                .andExpect(jsonPath("$.totalCount").value(2));

        verify(bulkJobs).create(eq(new BulkJobRequest(
                new Selection(SelectionMode.IDS, List.of(1001L, 1002L), null), 2L, List.of(101))));

        BulkJobResponse filterJob = new BulkJobResponse(10L, "PENDING", 2L, "FILTER", 50, 0, 0, 0, 0, 0, null,
                CREATED, null, null);
        when(bulkJobs.create(any(BulkJobRequest.class))).thenReturn(filterJob);

        mvc.perform(post("/api/bulk-jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "selection": {
                                    "mode": "FILTER",
                                    "filters": { "search": "harry", "categoryId": 1, "status": "ACTIVE" }
                                  },
                                  "attributeId": 2,
                                  "values": []
                                }
                                """))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", "/api/bulk-jobs/10"))
                .andExpect(jsonPath("$.selectionMode").value("FILTER"));

        verify(bulkJobs).create(eq(new BulkJobRequest(
                new Selection(SelectionMode.FILTER, null,
                        new ProductFilter("harry", 1L, ProductStatus.ACTIVE, null, null)),
                2L, List.of())));
    }

    @Test
    void createMapsValidationErrorsNotFoundAndMalformedJson() throws Exception {
        when(bulkJobs.create(any()))
                .thenThrow(ApiException.validation(List.of(
                        FieldViolation.of("selection", ViolationCodes.REQUIRED, "No products match the selection"))))
                .thenThrow(ApiException.notFound("ATTRIBUTE_NOT_FOUND", "Attribute 999 does not exist"));

        mvc.perform(post("/api/bulk-jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"selection":{"mode":"IDS","productIds":[]},"attributeId":2,"values":[]}
                                """))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("selection"));

        mvc.perform(post("/api/bulk-jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"selection":{"mode":"IDS","productIds":[1]},"attributeId":999,"values":[]}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ATTRIBUTE_NOT_FOUND"));

        mvc.perform(post("/api/bulk-jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void getReturnsJobStatusAnd404WhenMissing() throws Exception {
        BulkJobResponse running = new BulkJobResponse(9L, "RUNNING", 2L, "FILTER", 100, 40, 35, 3, 1, 1, null,
                CREATED, CREATED.plusSeconds(1), null);
        when(bulkJobs.get(9L)).thenReturn(running);

        mvc.perform(get("/api/bulk-jobs/{id}", 9L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RUNNING"))
                .andExpect(jsonPath("$.totalCount").value(100))
                .andExpect(jsonPath("$.processedCount").value(40))
                .andExpect(jsonPath("$.updatedCount").value(35))
                .andExpect(jsonPath("$.skippedCount").value(3))
                .andExpect(jsonPath("$.failedCount").value(1))
                .andExpect(jsonPath("$.conflictCount").value(1));

        when(bulkJobs.get(999L))
                .thenThrow(ApiException.notFound("BULK_JOB_NOT_FOUND", "Bulk job 999 does not exist"));
        mvc.perform(get("/api/bulk-jobs/{id}", 999L))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("BULK_JOB_NOT_FOUND"));
    }

    @Test
    void itemsBindsOutcomeAndPagingAndValidatesBounds() throws Exception {
        PageParams page = PageParams.of(0, 50, 50, 200);
        BulkJobItemResponse item = new BulkJobItemResponse(1002L, "Toy", "9780140439076", "SKIPPED",
                "ATTRIBUTE_NOT_APPLICABLE", "'Publisher' does not apply to the product's category");
        when(bulkJobs.items(9L, "PROBLEMS", page)).thenReturn(PageResponse.of(List.of(item), page, 1L));

        mvc.perform(get("/api/bulk-jobs/{id}/items", 9L).param("outcome", "PROBLEMS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].productId").value(1002))
                .andExpect(jsonPath("$.items[0].status").value("SKIPPED"))
                .andExpect(jsonPath("$.items[0].errorCode").value("ATTRIBUTE_NOT_APPLICABLE"))
                .andExpect(jsonPath("$.totalElements").value(1));

        verify(bulkJobs).items(9L, "PROBLEMS", page);

        mvc.perform(get("/api/bulk-jobs/{id}/items", 9L).param("size", "201"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));

        when(bulkJobs.items(9L, "BOGUS", page))
                .thenThrow(ApiException.badRequest("outcome must be one of PENDING, UPDATED, SKIPPED, FAILED, CONFLICT, PROBLEMS"));
        mvc.perform(get("/api/bulk-jobs/{id}/items", 9L).param("outcome", "BOGUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }
}
