package com.catalog.controller;

import java.net.URI;
import java.util.List;

import com.catalog.model.PageParams;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.catalog.dto.DictionaryValuePage;
import com.catalog.dto.DictionaryValueResponse;
import com.catalog.service.DictionaryService;

@RestController
@RequestMapping("/api/dictionaries/{dictionaryId}/values")
public class DictionaryController {

    private final DictionaryService dictionaryService;

    public DictionaryController(DictionaryService dictionaryService) {
        this.dictionaryService = dictionaryService;
    }

    /** Paginated autocomplete search, or resolution of specific ids when {@code ids} is given. */
    @GetMapping
    public DictionaryValuePage values(@PathVariable long dictionaryId,
                                      @RequestParam(required = false) String query,
                                      @RequestParam(required = false) List<Long> ids,
                                      @RequestParam(required = false) Integer page,
                                      @RequestParam(required = false) Integer size) {
        if (ids != null) {
            return dictionaryService.resolve(dictionaryId, ids);
        }
        return dictionaryService.search(dictionaryId, query, PageParams.of(page, size, 20, 100));
    }

    @PostMapping
    public ResponseEntity<DictionaryValueResponse> create(@PathVariable long dictionaryId,
                                                          @RequestBody CreateDictionaryValueRequest request) {
        DictionaryValueResponse created = dictionaryService.create(dictionaryId, request.value());
        return ResponseEntity.created(URI.create("/api/dictionaries/" + dictionaryId + "/values/" + created.id()))
                .body(created);
    }

    public record CreateDictionaryValueRequest(String value) {
    }
}
