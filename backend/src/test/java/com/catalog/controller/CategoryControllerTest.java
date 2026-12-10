package com.catalog.controller;

import java.util.List;

import com.catalog.model.AttributeDefinition;
import com.catalog.model.AttributeType;
import com.catalog.exception.ApiException;
import com.catalog.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import com.catalog.dto.CategoryResponse;
import com.catalog.model.AttributeAssignment;
import com.catalog.model.EffectiveAttributes;
import com.catalog.service.CategoryService;

@WebMvcTest(CategoryController.class)
@Import(GlobalExceptionHandler.class)
class CategoryControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    CategoryService categoryService;

    @Test
    void listSerializesCategoriesWithHierarchyMetadata() throws Exception {
        when(categoryService.findAll()).thenReturn(List.of(
                new CategoryResponse(1L, "Books", null, "Books", 0),
                new CategoryResponse(7L, "Fantasy", 1L, "Books / Fantasy", 1)));

        mvc.perform(get("/api/categories"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].parentId").doesNotExist())
                .andExpect(jsonPath("$[0].depth").value(0))
                .andExpect(jsonPath("$[1].id").value(7))
                .andExpect(jsonPath("$[1].parentId").value(1))
                .andExpect(jsonPath("$[1].path").value("Books / Fantasy"))
                .andExpect(jsonPath("$[1].depth").value(1));
    }

    @Test
    void effectiveAttributesMapsResolvedAttributesToResponseContract() throws Exception {
        AttributeDefinition author = new AttributeDefinition(1L, "author", "Author", AttributeType.TEXT, true, null);
        AttributeDefinition publisher = new AttributeDefinition(2L, "publisher", "Publisher",
                AttributeType.DICTIONARY, false, 10L);
        EffectiveAttributes effective = EffectiveAttributes.resolve(7L, List.of(
                new AttributeAssignment(7L, author, 1, true),
                new AttributeAssignment(7L, publisher, 0, false)));
        when(categoryService.effectiveAttributes(7L)).thenReturn(effective);

        mvc.perform(get("/api/categories/{id}/attributes", 7L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].code").value("author"))
                .andExpect(jsonPath("$[0].type").value("TEXT"))
                .andExpect(jsonPath("$[0].multiValued").value(true))
                .andExpect(jsonPath("$[0].required").value(true))
                .andExpect(jsonPath("$[0].inherited").value(true))
                .andExpect(jsonPath("$[1].id").value(2))
                .andExpect(jsonPath("$[1].type").value("DICTIONARY"))
                .andExpect(jsonPath("$[1].dictionaryId").value(10))
                .andExpect(jsonPath("$[1].required").value(false))
                .andExpect(jsonPath("$[1].inherited").value(false));
    }

    @Test
    void effectiveAttributesReturns404ForUnknownCategoryAnd400ForInvalidId() throws Exception {
        when(categoryService.effectiveAttributes(999L))
                .thenThrow(ApiException.notFound("CATEGORY_NOT_FOUND", "Category 999 does not exist"));

        mvc.perform(get("/api/categories/{id}/attributes", 999L))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("CATEGORY_NOT_FOUND"));

        mvc.perform(get("/api/categories/abc/attributes"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }
}
