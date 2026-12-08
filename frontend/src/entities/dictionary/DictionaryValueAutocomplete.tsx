import { Autocomplete, CircularProgress, TextField, type AutocompleteRenderInputParams } from '@mui/material';
import { useMemo, useState, type UIEvent } from 'react';
import { useDebouncedValue } from '../../shared/hooks/useDebouncedValue';
import { useDictionarySearch } from './api';
import type { DictionaryValue } from './types';

export const DICTIONARY_SEARCH_DEBOUNCE_MS = 300;

interface DictionaryValueAutocompleteProps {
  id?: string;
  dictionaryId: number;
  multiple: boolean;
  /** Selected values with labels; single-valued fields use at most one element. */
  value: DictionaryValue[];
  onChange: (values: DictionaryValue[]) => void;
  label: string;
  required?: boolean;
  error?: boolean;
  helperText?: string;
  placeholder?: string;
  onBlur?: () => void;
  /** Lets the parent offer "create value" pre-filled with what the user typed. */
  onInputTextChange?: (text: string) => void;
}

/**
 * Server-side searchable dictionary picker: debounced query, paged results loaded on scroll
 * (or when keyboard highlight reaches the last option). Never loads the whole dictionary.
 */
export function DictionaryValueAutocomplete({
  id,
  dictionaryId,
  multiple,
  value,
  onChange,
  label,
  required,
  error,
  helperText,
  placeholder,
  onBlur,
  onInputTextChange,
}: DictionaryValueAutocompleteProps) {
  const [open, setOpen] = useState(false);
  const [inputValue, setInputValue] = useState('');
  const [query, setQuery] = useState('');
  const debouncedQuery = useDebouncedValue(query.trim(), DICTIONARY_SEARCH_DEBOUNCE_MS);
  const search = useDictionarySearch(dictionaryId, debouncedQuery, open);

  const options = useMemo(() => search.data?.pages.flatMap((page) => page.items) ?? [], [search.data]);
  const lastOptionId = options.at(-1)?.id;
  const waitingForDebounce = query.trim() !== debouncedQuery;
  const loading = open && (search.isFetching || waitingForDebounce);

  const loadMore = () => {
    if (search.hasNextPage && !search.isFetchingNextPage) void search.fetchNextPage();
  };

  const onListboxScroll = (event: UIEvent<HTMLElement>) => {
    const list = event.currentTarget;
    if (list.scrollTop + list.clientHeight >= list.scrollHeight - 48) loadMore();
  };

  const renderInput = (params: AutocompleteRenderInputParams) => (
    <TextField
      {...params}
      label={label}
      required={required}
      error={error}
      helperText={helperText}
      placeholder={value.length === 0 ? placeholder : undefined}
      slotProps={{
        input: {
          ...params.InputProps,
          endAdornment: (
            <>
              {loading ? <CircularProgress color="inherit" size={16} aria-label="Loading values" /> : null}
              {params.InputProps.endAdornment}
            </>
          ),
        },
      }}
    />
  );

  const common = {
    id,
    open,
    onOpen: () => setOpen(true),
    onClose: () => setOpen(false),
    options,
    loading: open && options.length === 0 && loading,
    loadingText: 'Searching…',
    noOptionsText: debouncedQuery ? `No values match “${debouncedQuery}”` : 'No values',
    inputValue,
    onInputChange: (_: unknown, text: string, reason: string) => {
      setInputValue(text);
      // Only user typing drives the server query; selecting an option must not re-search for its label.
      if (reason === 'input') {
        setQuery(text);
        onInputTextChange?.(text);
      } else if (reason === 'clear' || reason === 'reset') {
        setQuery('');
      }
    },
    onHighlightChange: (_: unknown, option: DictionaryValue | null) => {
      if (option && option.id === lastOptionId) loadMore();
    },
    filterOptions: (x: DictionaryValue[]) => x,
    getOptionLabel: (option: DictionaryValue) => option.value,
    isOptionEqualToValue: (option: DictionaryValue, current: DictionaryValue) => option.id === current.id,
    onBlur,
    renderInput,
    slotProps: { listbox: { onScroll: onListboxScroll } },
    fullWidth: true,
  } as const;

  return multiple ? (
    <Autocomplete<DictionaryValue, true>
      {...common}
      multiple
      value={value}
      onChange={(_, selected) => onChange(selected)}
      filterSelectedOptions
    />
  ) : (
    <Autocomplete<DictionaryValue, false>
      {...common}
      value={value[0] ?? null}
      onChange={(_, selected) => onChange(selected ? [selected] : [])}
    />
  );
}
