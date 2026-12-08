import {
  Alert,
  AlertTitle,
  Autocomplete,
  Box,
  Button,
  Checkbox,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  FormControlLabel,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import { useId, useMemo, useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import { useAttributes } from '../../entities/attribute/api';
import { AttributeField } from '../../entities/attribute/fields/AttributeField';
import { toApiValues, validateAttributeValue, type AttributeFormValue } from '../../entities/attribute/formValue';
import type { AttributeDefinition } from '../../entities/attribute/types';
import { useCategories } from '../../entities/category/api';
import { useDictionaryValuesByIds } from '../../entities/dictionary/api';
import type { ProductFilters } from '../../entities/product/types';
import { errorMessage, isApiError } from '../../shared/api/ApiError';
import { pluralize } from '../../shared/utils/format';
import { useCreateBulkJob, type BulkJobRequest, type BulkTarget } from './api';

interface BulkUpdateDialogProps {
  target: BulkTarget;
  onClose: () => void;
}

const TYPE_LABELS = { TEXT: 'text', NUMBER: 'number', BOOLEAN: 'yes/no', DICTIONARY: 'dictionary' } as const;

export function BulkUpdateDialog({ target, onClose }: BulkUpdateDialogProps) {
  const navigate = useNavigate();
  const titleId = useId();
  const attributes = useAttributes();
  const create = useCreateBulkJob();
  const [attribute, setAttribute] = useState<AttributeDefinition | null>(null);
  const [value, setValue] = useState<AttributeFormValue>([]);
  const [clearValues, setClearValues] = useState(false);
  const [validation, setValidation] = useState<string | null>(null);

  const count = target.mode === 'IDS' ? target.productIds.length : target.totalCount;
  const targetLabel =
    target.mode === 'IDS' ? `${pluralize(count, 'selected product')}` : `All ${pluralize(count, 'product')} matching current filters`;

  const submit = (event: FormEvent) => {
    event.preventDefault();
    if (!attribute) {
      setValidation('Choose an attribute');
      return;
    }
    const invalid = validateAttributeValue(attribute, value);
    if (!clearValues && invalid !== true) {
      setValidation(invalid);
      return;
    }
    const values = clearValues ? [] : toApiValues(attribute, value);
    if (!clearValues && values.length === 0) {
      setValidation('Enter a value, or choose “Clear values” to remove the attribute’s values');
      return;
    }
    setValidation(null);
    const request: BulkJobRequest = {
      selection: target.mode === 'IDS' ? { mode: 'IDS', productIds: target.productIds } : { mode: 'FILTER', filters: target.filters },
      attributeId: attribute.id,
      values,
    };
    create.mutate(request, { onSuccess: (job) => void navigate(`/bulk-jobs/${job.id}`) });
  };

  return (
    <Dialog open onClose={create.isPending ? undefined : onClose} aria-labelledby={titleId} maxWidth="sm" fullWidth>
      <form onSubmit={submit} noValidate>
        <DialogTitle id={titleId}>Bulk update</DialogTitle>
        <DialogContent>
          <Stack spacing={2.5}>
            <Alert severity="info" icon={false}>
              <AlertTitle sx={{ mb: target.mode === 'FILTER' ? 0.5 : 0 }}>Target: {targetLabel}</AlertTitle>
              {target.mode === 'FILTER' ? <FilterSummary filters={target.filters} /> : null}
            </Alert>

            <Autocomplete<AttributeDefinition>
              options={attributes.data ?? []}
              loading={attributes.isLoading}
              value={attribute}
              onChange={(_, next) => {
                setAttribute(next);
                setValue([]);
                setValidation(null);
              }}
              getOptionLabel={(a) => a.name}
              isOptionEqualToValue={(a, b) => a.id === b.id}
              renderOption={({ key, ...props }, a) => (
                <li key={key} {...props}>
                  <Box>
                    {a.name}{' '}
                    <Typography component="span" variant="caption" color="text.secondary" sx={{ ml: 0.5 }}>
                      {TYPE_LABELS[a.type]}
                      {a.multiValued ? ', multiple values' : ''}
                    </Typography>
                  </Box>
                </li>
              )}
              renderInput={(params) => (
                <TextField
                  {...params}
                  label="Attribute"
                  required
                  error={attributes.isError}
                  helperText={attributes.isError ? 'Attributes could not be loaded' : undefined}
                />
              )}
            />

            {attribute ? (
              <>
                <Typography variant="body2" color="text.secondary">
                  {attribute.multiValued
                    ? 'This attribute has multiple values. The entered values replace the whole existing list on every product.'
                    : 'The entered value replaces the current value on every product.'}{' '}
                  Products whose category does not have this attribute, and ACTIVE products that would lose a required value, are skipped
                  and reported.
                </Typography>
                {!clearValues ? (
                  <AttributeField key={attribute.id} definition={attribute} value={value} onChange={setValue} />
                ) : null}
                <FormControlLabel
                  control={<Checkbox checked={clearValues} onChange={(event) => setClearValues(event.target.checked)} />}
                  label="Clear values (remove this attribute’s values from the products)"
                />
              </>
            ) : null}

            {validation ? <Alert severity="warning">{validation}</Alert> : null}
            {create.error ? <CreateError error={create.error} /> : null}
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={onClose} disabled={create.isPending}>
            Cancel
          </Button>
          <Button type="submit" variant="contained" loading={create.isPending} disabled={!attribute}>
            {clearValues ? 'Clear values on' : 'Update'} {pluralize(count, 'product')}
          </Button>
        </DialogActions>
      </form>
    </Dialog>
  );
}

function CreateError({ error }: { error: Error }) {
  const details = isApiError(error) ? error.errors : [];
  return (
    <Alert severity="error">
      <AlertTitle>The bulk update could not be started</AlertTitle>
      {errorMessage(error)}
      {details.length > 0 ? (
        <Box component="ul" sx={{ m: 0, mt: 0.5, pl: 2.5 }}>
          {details.map((d, index) => (
            <li key={index}>{d.message}</li>
          ))}
        </Box>
      ) : null}
    </Alert>
  );
}

function FilterSummary({ filters }: { filters: ProductFilters }) {
  const { data: categories } = useCategories();
  const { data: attributes } = useAttributes('DICTIONARY');
  const dictionaryAttribute = attributes?.find((a) => a.id === filters.attributeId);
  const { data: dictionaryValues } = useDictionaryValuesByIds(
    dictionaryAttribute?.dictionaryId ?? null,
    filters.dictionaryValueId !== undefined ? [filters.dictionaryValueId] : [],
  );
  const parts = useMemo(() => {
    const result: string[] = [];
    if (filters.search) result.push(`Search “${filters.search}”`);
    if (filters.categoryId !== undefined) {
      result.push(`Category ${categories?.find((c) => c.id === filters.categoryId)?.path ?? `#${filters.categoryId}`} (incl. subcategories)`);
    }
    if (filters.status) result.push(`Status ${filters.status === 'ACTIVE' ? 'Active' : 'Draft'}`);
    if (filters.attributeId !== undefined) {
      const label = dictionaryValues?.[0]?.value ?? `#${filters.dictionaryValueId}`;
      result.push(`${dictionaryAttribute?.name ?? `Attribute #${filters.attributeId}`} = ${label}`);
    }
    return result;
  }, [filters, categories, dictionaryAttribute, dictionaryValues]);

  return (
    <Typography variant="body2">{parts.length > 0 ? parts.join(' · ') : 'No filters — every product in the catalog'}</Typography>
  );
}
