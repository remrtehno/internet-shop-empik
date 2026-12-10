package com.catalog.service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.catalog.exception.ApiException;
import com.catalog.exception.FieldViolation;
import com.catalog.exception.ViolationCodes;
import com.catalog.model.PageParams;
import org.springframework.stereotype.Service;
import com.catalog.dto.DictionaryValuePage;
import com.catalog.dto.DictionaryValueResponse;
import com.catalog.repository.DictionaryValueRepository;

@Service
public class DictionaryService {

    static final int MAX_VALUE_LENGTH = 500;
    static final int MAX_RESOLVE_IDS = 100;
    private static final int MAX_QUERY_LENGTH = 200;

    private final DictionaryValueRepository values;

    public DictionaryService(DictionaryValueRepository values) {
        this.values = values;
    }

    public DictionaryValuePage search(long dictionaryId, String query, PageParams page) {
        requireDictionary(dictionaryId);
        String term = query == null ? "" : query.strip();
        if (term.length() > MAX_QUERY_LENGTH) {
            throw ApiException.badRequest("query must be at most " + MAX_QUERY_LENGTH + " characters");
        }
        String normalized = term.isEmpty() ? null : escapeLike(term.toLowerCase(Locale.ROOT));
        List<DictionaryValueResponse> rows = values.search(dictionaryId, normalized, page.offset(), page.size() + 1);
        boolean hasNext = rows.size() > page.size();
        return new DictionaryValuePage(hasNext ? rows.subList(0, page.size()) : rows, page.page(), page.size(), hasNext);
    }

    /** Resolves already-selected ids (e.g. to render an editor); unknown ids are omitted, request order is kept. */
    public DictionaryValuePage resolve(long dictionaryId, List<Long> ids) {
        requireDictionary(dictionaryId);
        LinkedHashSet<Long> unique = new LinkedHashSet<>(ids);
        if (unique.size() > MAX_RESOLVE_IDS) {
            throw ApiException.badRequest("at most " + MAX_RESOLVE_IDS + " ids can be resolved at once");
        }
        Map<Long, DictionaryValueResponse> found = values.findByIds(dictionaryId, unique).stream()
                .collect(Collectors.toMap(DictionaryValueResponse::id, Function.identity()));
        List<DictionaryValueResponse> ordered = new ArrayList<>();
        for (Long id : unique) {
            Optional.ofNullable(found.get(id)).ifPresent(ordered::add);
        }
        return new DictionaryValuePage(ordered, 0, Math.max(ordered.size(), 1), false);
    }

    /**
     * Creates a value. Duplicates (case-insensitive, trimmed) are reported as 409 carrying the existing value so a
     * client can simply select it. Concurrent creation of the same value yields exactly one row.
     */
    public DictionaryValueResponse create(long dictionaryId, String rawValue) {
        requireDictionary(dictionaryId);
        String value = rawValue == null ? "" : rawValue.strip();
        if (value.isEmpty()) {
            throw ApiException.validation(List.of(FieldViolation.of("value", ViolationCodes.REQUIRED,
                    "Value must not be blank")));
        }
        if (value.length() > MAX_VALUE_LENGTH) {
            throw ApiException.validation(List.of(FieldViolation.of("value", ViolationCodes.INVALID_LENGTH,
                    "Value must be at most " + MAX_VALUE_LENGTH + " characters")));
        }
        Optional<Long> id = values.insertIfAbsent(dictionaryId, value);
        if (id.isPresent()) {
            return new DictionaryValueResponse(id.get(), value);
        }
        DictionaryValueResponse existing = values.findByNormalizedValue(dictionaryId, value)
                .orElseThrow(() -> new IllegalStateException("Conflicting dictionary value not found"));
        throw ApiException.conflict("DICTIONARY_VALUE_ALREADY_EXISTS",
                        "The value '" + existing.value() + "' already exists in this dictionary")
                .with("existingValue", existing);
    }

    private void requireDictionary(long dictionaryId) {
        if (!values.dictionaryExists(dictionaryId)) {
            throw ApiException.notFound("DICTIONARY_NOT_FOUND", "Dictionary " + dictionaryId + " does not exist");
        }
    }

    static String escapeLike(String term) {
        return term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
