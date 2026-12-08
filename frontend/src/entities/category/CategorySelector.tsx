import { Autocomplete, TextField } from '@mui/material';
import { useMemo } from 'react';
import { useCategories } from './api';
import type { Category } from './types';

interface CategorySelectorProps {
  value: number | null;
  onChange: (categoryId: number | null) => void;
  label?: string;
  required?: boolean;
  error?: boolean;
  helperText?: string;
  onBlur?: () => void;
  fullWidth?: boolean;
}

export function CategorySelector({
  value,
  onChange,
  label = 'Category',
  required,
  error,
  helperText,
  onBlur,
  fullWidth = true,
}: CategorySelectorProps) {
  const { data: categories = [], isLoading, isError } = useCategories();
  const selected = useMemo(() => categories.find((c) => c.id === value) ?? null, [categories, value]);

  return (
    <Autocomplete<Category>
      options={categories}
      value={selected}
      loading={isLoading}
      onChange={(_, category) => onChange(category?.id ?? null)}
      onBlur={onBlur}
      getOptionLabel={(category) => category.path}
      isOptionEqualToValue={(option, current) => option.id === current.id}
      fullWidth={fullWidth}
      renderOption={({ key, ...props }, category) => (
        <li key={key} {...props} style={{ paddingLeft: 12 + category.depth * 12 }}>
          {category.path}
        </li>
      )}
      renderInput={(params) => (
        <TextField
          {...params}
          label={label}
          required={required}
          error={error || isError}
          helperText={isError ? 'Categories could not be loaded' : helperText}
        />
      )}
    />
  );
}
