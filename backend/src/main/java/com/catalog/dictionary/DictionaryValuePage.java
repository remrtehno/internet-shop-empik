package com.catalog.dictionary;

import java.util.List;

/** Autocomplete page. {@code hasNext} instead of a total count avoids counting large match sets per keystroke. */
public record DictionaryValuePage(List<DictionaryValueResponse> items, int page, int size, boolean hasNext) {
}
