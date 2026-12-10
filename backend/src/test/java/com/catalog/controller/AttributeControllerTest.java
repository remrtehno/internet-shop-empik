package com.catalog.controller;

import java.util.List;

import com.catalog.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import com.catalog.dto.AttributeResponse;
import com.catalog.model.AttributeType;
import com.catalog.repository.AttributeRepository;

@WebMvcTest(AttributeController.class)
@Import(GlobalExceptionHandler.class)
class AttributeControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    AttributeRepository attributes;

    @Test
    void listWithoutTypeReturnsAllAttributes() throws Exception {
        when(attributes.findAll(null)).thenReturn(List.of(
                new AttributeResponse(1L, "author", "Author", AttributeType.TEXT, true, null, null),
                new AttributeResponse(2L, "publisher", "Publisher", AttributeType.DICTIONARY, false, 10L, "Publishers")));

        mvc.perform(get("/api/attributes"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].code").value("author"))
                .andExpect(jsonPath("$[0].type").value("TEXT"))
                .andExpect(jsonPath("$[1].code").value("publisher"))
                .andExpect(jsonPath("$[1].dictionaryId").value(10))
                .andExpect(jsonPath("$[1].dictionaryName").value("Publishers"));

        verify(attributes).findAll(null);
    }

    @Test
    void listWithTypeBindsAttributeTypeEnum() throws Exception {
        when(attributes.findAll(AttributeType.DICTIONARY)).thenReturn(List.of(
                new AttributeResponse(2L, "publisher", "Publisher", AttributeType.DICTIONARY, false, 10L, "Publishers")));

        mvc.perform(get("/api/attributes").param("type", "DICTIONARY"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].type").value("DICTIONARY"));

        verify(attributes).findAll(AttributeType.DICTIONARY);
    }

    @Test
    void listRejectsUnknownAttributeTypeWith400() throws Exception {
        mvc.perform(get("/api/attributes").param("type", "DATE"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));

        verifyNoInteractions(attributes);
    }
}
