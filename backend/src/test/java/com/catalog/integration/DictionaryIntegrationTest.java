package com.catalog.integration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.catalog.exception.ApiException;
import com.catalog.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import com.catalog.service.DictionaryService;

class DictionaryIntegrationTest extends IntegrationTest {

    @Autowired
    DictionaryService dictionaryService;

    long dictionary;

    @BeforeEach
    void setUp() {
        dictionary = catalog.dictionary("Publishers");
    }

    @Test
    void createsTrimmedValueAndRejectsCaseAndWhitespaceVariantsAsDuplicates() throws Exception {
        long id = body(mvc.perform(post("/api/dictionaries/{id}/values", dictionary)
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("value", "  Penguin "))))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.value").value("Penguin"))
                .andReturn()).get("id").asLong();

        for (String variant : List.of("penguin", " PENGUIN", "Penguin\t")) {
            mvc.perform(post("/api/dictionaries/{id}/values", dictionary)
                            .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("value", variant))))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("DICTIONARY_VALUE_ALREADY_EXISTS"))
                    .andExpect(jsonPath("$.existingValue.id").value(id))
                    .andExpect(jsonPath("$.existingValue.value").value("Penguin"));
        }
    }

    @Test
    void databaseConstraintRejectsDuplicatesEvenWithoutTheService() {
        catalog.dictionaryValue(dictionary, "Harper");
        assertThatThrownBy(() -> catalog.dictionaryValue(dictionary, "HARPER"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> catalog.dictionaryValue(dictionary, " Harper"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void rejectsBlankValues() throws Exception {
        mvc.perform(post("/api/dictionaries/{id}/values", dictionary)
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("value", "   "))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].code").value("REQUIRED"));
    }

    @Test
    void concurrentCreationOfTheSameValueYieldsExactlyOneRow() throws Exception {
        int threads = 12;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            String variant = i % 2 == 0 ? "Bloomsbury" : " bloomsbury ";
            futures.add(pool.submit(() -> {
                start.await();
                try {
                    dictionaryService.create(dictionary, variant);
                    return "created";
                } catch (ApiException e) {
                    return e.code();
                }
            }));
        }
        start.countDown();
        List<String> outcomes = new ArrayList<>();
        for (Future<String> f : futures) {
            outcomes.add(f.get(30, TimeUnit.SECONDS));
        }
        pool.shutdown();

        assertThat(outcomes).filteredOn("created"::equals).hasSize(1);
        assertThat(outcomes).filteredOn("DICTIONARY_VALUE_ALREADY_EXISTS"::equals).hasSize(threads - 1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM dictionary_value WHERE dictionary_id = ?", Long.class,
                dictionary)).isEqualTo(1);
    }

    @Test
    void searchRanksPrefixMatchesFirstAndPaginatesWithHasNext() throws Exception {
        catalog.dictionaryValue(dictionary, "Big Penguin House");
        catalog.dictionaryValue(dictionary, "Penguin Random House");
        catalog.dictionaryValue(dictionary, "Penguin Classics");
        catalog.dictionaryValue(dictionary, "Orbit");

        mvc.perform(get("/api/dictionaries/{id}/values?query=PENG&size=2", dictionary))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].value").value("Penguin Classics"))
                .andExpect(jsonPath("$.items[1].value").value("Penguin Random House"))
                .andExpect(jsonPath("$.hasNext").value(true));

        mvc.perform(get("/api/dictionaries/{id}/values?query=peng&size=2&page=1", dictionary))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].value").value("Big Penguin House"))
                .andExpect(jsonPath("$.hasNext").value(false));

        mvc.perform(get("/api/dictionaries/{id}/values?query=_", dictionary))
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void resolvesSelectedIdsInRequestOrder() throws Exception {
        long a = catalog.dictionaryValue(dictionary, "Alpha");
        long b = catalog.dictionaryValue(dictionary, "Beta");
        long foreign = catalog.dictionaryValue(catalog.dictionary("Other"), "Gamma");

        mvc.perform(get("/api/dictionaries/{id}/values?ids={b},{a},{foreign}", dictionary, b, a, foreign))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].id").value(b))
                .andExpect(jsonPath("$.items[1].id").value(a));
    }

    @Test
    void unknownDictionaryIs404() throws Exception {
        mvc.perform(get("/api/dictionaries/{id}/values", 987_654_321L))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DICTIONARY_NOT_FOUND"));
    }
}
