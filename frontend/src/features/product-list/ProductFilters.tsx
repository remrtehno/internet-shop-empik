import { Box, Button, FormControl, InputAdornment, InputLabel, MenuItem, Select, TextField } from '@mui/material';
import SearchIcon from '@mui/icons-material/Search';
import { useEffect, useState } from 'react';
import { useAttributes } from '../../entities/attribute/api';
import { CategorySelector } from '../../entities/category/CategorySelector';
import { useDictionaryValuesByIds } from '../../entities/dictionary/api';
import { DictionaryValueAutocomplete } from '../../entities/dictionary/DictionaryValueAutocomplete';
import type { DictionaryValue } from '../../entities/dictionary/types';
import type { ProductFilters as Filters, ProductStatus } from '../../entities/product/types';
import { useDebouncedValue } from '../../shared/hooks/useDebouncedValue';
import { hasActiveFilters, type FilterPatch } from './listUrlState';

export const SEARCH_DEBOUNCE_MS = 300;

interface ProductFiltersProps {
  filters: Filters;
  onChange: (patch: FilterPatch, options?: { replace?: boolean }) => void;
  onClear: () => void;
}

export function ProductFilters({ filters, onChange, onClear }: ProductFiltersProps) {
  // Remounts the dictionary filter on "Clear filters" so its not-yet-applied attribute choice is dropped too.
  const [clearCount, setClearCount] = useState(0);
  return (
    <Box
      component="section"
      aria-label="Product filters"
      sx={{ display: 'grid', gap: 1.5, gridTemplateColumns: { xs: '1fr', md: '2fr 2fr 1fr', lg: '2fr 2fr 1fr 3fr auto' }, alignItems: 'start' }}
    >
      <SearchField value={filters.search ?? ''} onChange={(search) => onChange({ search: search || undefined }, { replace: true })} />
      <CategorySelector
        label="Category"
        value={filters.categoryId ?? null}
        onChange={(categoryId) => onChange({ categoryId: categoryId ?? undefined })}
        helperText="Includes subcategories"
      />
      <FormControl fullWidth>
        <InputLabel id="status-filter-label">Status</InputLabel>
        <Select
          labelId="status-filter-label"
          label="Status"
          value={filters.status ?? ''}
          onChange={(event) => onChange({ status: (event.target.value || undefined) as ProductStatus | undefined })}
        >
          <MenuItem value="">Any status</MenuItem>
          <MenuItem value="DRAFT">Draft</MenuItem>
          <MenuItem value="ACTIVE">Active</MenuItem>
        </Select>
      </FormControl>
      <DictionaryFilter
        key={clearCount}
        attributeId={filters.attributeId}
        dictionaryValueId={filters.dictionaryValueId}
        onChange={(attributeId, dictionaryValueId) => onChange({ attributeId, dictionaryValueId })}
      />
      <Button
        onClick={() => {
          setClearCount((count) => count + 1);
          onClear();
        }}
        disabled={!hasActiveFilters(filters)}
        sx={{ height: 40 }}
      >
        Clear filters
      </Button>
    </Box>
  );
}

function SearchField({ value, onChange }: { value: string; onChange: (value: string) => void }) {
  const [text, setText] = useState(value);
  const debounced = useDebouncedValue(text.trim(), SEARCH_DEBOUNCE_MS);

  // Only the user's debounced input is pushed to the URL...
  useEffect(() => {
    if (debounced !== value) onChange(debounced);
  }, [debounced]);

  // ...and URL changes made elsewhere (clear filters, back/forward) are pulled into the input.
  useEffect(() => {
    if (value !== debounced) setText(value);
  }, [value]);

  return (
    <TextField
      label="Search"
      placeholder="Name or EAN"
      value={text}
      onChange={(event) => setText(event.target.value)}
      fullWidth
      slotProps={{
        input: {
          startAdornment: (
            <InputAdornment position="start">
              <SearchIcon fontSize="small" aria-hidden />
            </InputAdornment>
          ),
        },
        htmlInput: { 'aria-label': 'Search products by name or EAN', maxLength: 200 },
      }}
    />
  );
}

interface DictionaryFilterProps {
  attributeId: number | undefined;
  dictionaryValueId: number | undefined;
  onChange: (attributeId: number | undefined, dictionaryValueId: number | undefined) => void;
}

/** The URL holds attributeId + dictionaryValueId together; a chosen attribute without a value is local only. */
function DictionaryFilter({ attributeId, dictionaryValueId, onChange }: DictionaryFilterProps) {
  const { data: attributes = [] } = useAttributes('DICTIONARY');
  const [pendingAttributeId, setPendingAttributeId] = useState<number | undefined>(undefined);
  const [picked, setPicked] = useState<DictionaryValue | null>(null);
  const effectiveAttributeId = attributeId ?? pendingAttributeId;
  const attribute = attributes.find((a) => a.id === effectiveAttributeId);
  const dictionaryId = attribute?.dictionaryId ?? null;
  const needsLabel = dictionaryValueId !== undefined && picked?.id !== dictionaryValueId;
  const { data: resolved = [] } = useDictionaryValuesByIds(dictionaryId, needsLabel ? [dictionaryValueId] : []);
  const selectedValue = picked?.id === dictionaryValueId ? picked : resolved.find((v) => v.id === dictionaryValueId);

  return (
    <Box sx={{ display: 'grid', gap: 1.5, gridTemplateColumns: '1fr 1fr' }}>
      <FormControl fullWidth>
        <InputLabel id="dictionary-attribute-filter-label">Attribute</InputLabel>
        <Select
          labelId="dictionary-attribute-filter-label"
          label="Attribute"
          value={attribute ? String(attribute.id) : ''}
          onChange={(event) => {
            const id = event.target.value ? Number(event.target.value) : undefined;
            setPendingAttributeId(id);
            if (attributeId !== undefined) onChange(undefined, undefined);
          }}
        >
          <MenuItem value="">Any attribute</MenuItem>
          {attributes.map((a) => (
            <MenuItem key={a.id} value={String(a.id)}>
              {a.name}
            </MenuItem>
          ))}
        </Select>
      </FormControl>
      {dictionaryId !== null && effectiveAttributeId !== undefined ? (
        <DictionaryValueAutocomplete
          key={dictionaryId}
          dictionaryId={dictionaryId}
          multiple={false}
          label={`${attribute?.name ?? 'Attribute'} value`}
          value={selectedValue ? [selectedValue] : []}
          onChange={(values) => {
            const selected = values[0];
            setPicked(selected ?? null);
            if (selected) onChange(effectiveAttributeId, selected.id);
            else {
              setPendingAttributeId(effectiveAttributeId);
              onChange(undefined, undefined);
            }
          }}
          placeholder="Search values"
        />
      ) : (
        <TextField label="Value" disabled placeholder="Choose an attribute first" fullWidth />
      )}
    </Box>
  );
}
