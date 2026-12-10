package com.catalog.controller;

import java.util.List;

import com.catalog.exception.ApiException;
import com.catalog.exception.FieldViolation;
import com.catalog.exception.GlobalExceptionHandler;
import com.catalog.exception.ViolationCodes;
import com.catalog.model.PageParams;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import com.catalog.dto.DictionaryValuePage;
import com.catalog.dto.DictionaryValueResponse;
import com.catalog.service.DictionaryService;

@WebMvcTest(DictionaryController.class)
@Import(GlobalExceptionHandler.class)
class DictionaryControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    DictionaryService dictionaryService;

    @Test
    void valuesDelegatesToSearchWithDefaultAndExplicitPaging() throws Exception {
        PageParams defaultPage = PageParams.of(null, null, 20, 100);
        when(dictionaryService.search(5L, "pen", defaultPage))
                .thenReturn(new DictionaryValuePage(List.of(new DictionaryValueResponse(101L, "Penguin")), 0, 20, true));

        mvc.perform(get("/api/dictionaries/{id}/values", 5L).param("query", "pen"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(101))
                .andExpect(jsonPath("$.items[0].value").value("Penguin"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.hasNext").value(true));

        verify(dictionaryService).search(5L, "pen", defaultPage);
    }

    @Test
    void valuesDelegatesToResolveWhenIdsParameterIsProvided() throws Exception {
        when(dictionaryService.resolve(5L, List.of(102L, 101L)))
                .thenReturn(new DictionaryValuePage(List.of(
                        new DictionaryValueResponse(102L, "Harper"),
                        new DictionaryValueResponse(101L, "Penguin")), 0, 2, false));

        mvc.perform(get("/api/dictionaries/{id}/values", 5L).param("ids", "102,101"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].id").value(102))
                .andExpect(jsonPath("$.items[1].id").value(101))
                .andExpect(jsonPath("$.hasNext").value(false));

        verify(dictionaryService).resolve(5L, List.of(102L, 101L));
    }

    @Test
    void valuesRejectsOutOfBoundsPagingAndReturns404WhenDictionaryMissing() throws Exception {
        mvc.perform(get("/api/dictionaries/{id}/values", 5L).param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
        verifyNoInteractions(dictionaryService);

        when(dictionaryService.search(999L, null, PageParams.of(null, null, 20, 100)))
                .thenThrow(ApiException.notFound("DICTIONARY_NOT_FOUND", "Dictionary 999 does not exist"));

        mvc.perform(get("/api/dictionaries/{id}/values", 999L))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("DICTIONARY_NOT_FOUND"));
    }

    @Test
    void createReturns201WithLocationHeader() throws Exception {
        when(dictionaryService.create(5L, " Penguin "))
                .thenReturn(new DictionaryValueResponse(50001L, "Penguin"));

        mvc.perform(post("/api/dictionaries/{id}/values", 5L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"value":" Penguin "}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/dictionaries/5/values/50001"))
                .andExpect(jsonPath("$.id").value(50001))
                .andExpect(jsonPath("$.value").value("Penguin"));
    }

    @Test
    void createMapsDuplicateValueValidationErrorAndMalformedJson() throws Exception {
        when(dictionaryService.create(5L, "penguin")).thenThrow(
                ApiException.conflict("DICTIONARY_VALUE_ALREADY_EXISTS",
                                "The value 'Penguin' already exists in this dictionary")
                        .with("existingValue", new DictionaryValueResponse(101L, "Penguin")));

        mvc.perform(post("/api/dictionaries/{id}/values", 5L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"value":"penguin"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DICTIONARY_VALUE_ALREADY_EXISTS"))
                .andExpect(jsonPath("$.existingValue.id").value(101))
                .andExpect(jsonPath("$.existingValue.value").value("Penguin"));

        when(dictionaryService.create(5L, "race")).thenThrow(new DataIntegrityViolationException(
                "duplicate key value violates unique constraint \"uq_dictionary_value_normalized\""));
        mvc.perform(post("/api/dictionaries/{id}/values", 5L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"value":"race"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DICTIONARY_VALUE_ALREADY_EXISTS"));

        when(dictionaryService.create(5L, "  ")).thenThrow(ApiException.validation(List.of(
                FieldViolation.of("value", ViolationCodes.REQUIRED, "Value must not be blank"))));
        mvc.perform(post("/api/dictionaries/{id}/values", 5L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"value":"  "}
                                """))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("value"))
                .andExpect(jsonPath("$.errors[0].code").value("REQUIRED"));

        mvc.perform(post("/api/dictionaries/{id}/values", 5L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{bad-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }
}
