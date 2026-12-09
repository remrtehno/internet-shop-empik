import {
  Alert,
  Box,
  Button,
  Chip,
  CircularProgress,
  FormControl,
  FormHelperText,
  InputLabel,
  MenuItem,
  Paper,
  Select,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import { useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef, useState } from 'react';
import { Controller, useForm, useWatch } from 'react-hook-form';
import { Link as RouterLink, useNavigate } from 'react-router-dom';
import type { CategoryAttribute } from '../../entities/attribute/types';
import { categoryAttributesQuery, useCategoryAttributes } from '../../entities/category/api';
import { CategorySelector } from '../../entities/category/CategorySelector';
import { useSaveProduct } from '../../entities/product/api';
import { CompletenessIndicator } from '../../entities/product/CompletenessIndicator';
import { ProductStatusChip } from '../../entities/product/ProductStatusChip';
import type { ProductDetails, ProductStatus } from '../../entities/product/types';
import { errorMessage, isApiError } from '../../shared/api/ApiError';
import { ConfirmDialog } from '../../shared/components/ConfirmDialog';
import { ErrorState } from '../../shared/components/ErrorState';
import { useNotify } from '../../shared/components/SnackbarProvider';
import { useUnsavedChangesGuard } from '../../shared/hooks/useUnsavedChangesGuard';
import { EAN_RULE_MESSAGE, isValidEan } from '../../shared/utils/ean';
import { formatDateTime } from '../../shared/utils/format';
import { ConflictDialog } from './ConflictDialog';
import { DynamicAttributeForm } from './DynamicAttributeForm';
import {
  attributeFieldName,
  discardedOnCategoryChange,
  emptyFormValues,
  missingRequired,
  toFormValues,
  toWriteRequest,
  type ProductFormValues,
} from './formModel';
import { ValidationErrors, type ValidationMessage } from './ValidationErrors';

/** ProblemDetail `field` paths that map onto a top-level form field. */
const CORE_FIELDS: Record<string, keyof ProductFormValues> = {
  name: 'name',
  ean: 'ean',
  categoryId: 'categoryId',
  status: 'status',
};
const CORE_LABELS: Record<keyof ProductFormValues, string> = {
  name: 'Name',
  ean: 'EAN',
  categoryId: 'Category',
  status: 'Status',
  attributes: 'Attributes',
};

interface ProductFormProps {
  product: ProductDetails | null;
  /** Refetches the product from the server; resolves with the latest state. */
  onReload: () => Promise<ProductDetails | undefined>;
}

interface PendingCategoryChange {
  categoryId: number | null;
  discarded: CategoryAttribute[];
}

interface ServerProblem {
  title: string;
  messages: ValidationMessage[];
}

export function ProductForm({ product, onReload }: ProductFormProps) {
  const navigate = useNavigate();
  const notify = useNotify();
  const queryClient = useQueryClient();
  const form = useForm<ProductFormValues>({ defaultValues: product ? toFormValues(product) : emptyFormValues });
  const { control, handleSubmit, reset, setValue, setError, getValues, formState } = form;

  const categoryId = useWatch({ control, name: 'categoryId' });
  const status = useWatch({ control, name: 'status' });
  const attributeValues = useWatch({ control, name: 'attributes' });
  const definitionsQuery = useCategoryAttributes(categoryId);
  const definitions = definitionsQuery.data ?? [];
  const missing = categoryId !== null && definitionsQuery.data ? missingRequired(definitions, attributeValues) : [];

  const save = useSaveProduct(product?.id ?? null);
  const [problem, setProblem] = useState<ServerProblem | null>(null);
  const [conflict, setConflict] = useState<{ currentVersion: number | undefined } | null>(null);
  const [reloading, setReloading] = useState(false);
  const [pendingCategory, setPendingCategory] = useState<PendingCategoryChange | null>(null);
  const categoryRequest = useRef(0);
  const { blocker, allowNextNavigation } = useUnsavedChangesGuard(formState.isDirty && !save.isPending);

  // Reset only when the server state itself changes (initial load, save response, reload).
  const lastResetFrom = useRef(product);
  useEffect(() => {
    if (product && product !== lastResetFrom.current) {
      lastResetFrom.current = product;
      reset(toFormValues(product));
    }
  }, [product, reset]);

  const applyCategory = (next: number | null, discarded: CategoryAttribute[]) => {
    for (const definition of discarded) setValue(attributeFieldName(definition.id), [], { shouldDirty: true });
    setValue('categoryId', next, { shouldDirty: true, shouldValidate: formState.isSubmitted });
  };

  const requestCategoryChange = async (next: number | null) => {
    const request = ++categoryRequest.current;
    const definitionsOf = (id: number | null): Promise<CategoryAttribute[]> =>
      id === null ? Promise.resolve([]) : queryClient.fetchQuery(categoryAttributesQuery(id));
    let currentDefinitions: CategoryAttribute[];
    let nextDefinitions: CategoryAttribute[];
    try {
      // The current definitions may not have loaded yet; comparing against an empty list would skip the confirmation.
      [currentDefinitions, nextDefinitions] = await Promise.all([definitionsOf(getValues('categoryId')), definitionsOf(next)]);
    } catch (error) {
      notify(`Category attributes could not be loaded: ${errorMessage(error)}`, 'error');
      return;
    }
    // A newer selection was made while this one was loading.
    if (request !== categoryRequest.current) return;
    const discarded = discardedOnCategoryChange(currentDefinitions, nextDefinitions, getValues('attributes'));
    if (discarded.length > 0) setPendingCategory({ categoryId: next, discarded });
    else applyCategory(next, []);
  };

  const onSubmit = handleSubmit((values) => {
    setProblem(null);
    const body = toWriteRequest(values, definitions, product?.version);
    save.mutate(body, {
      onSuccess: (saved) => {
        if (product === null) {
          notify(`Product “${saved.name}” created`);
          allowNextNavigation();
          void navigate(`/products/${saved.id}`, { replace: true });
        } else {
          notify(`Product “${saved.name}” saved`);
        }
      },
      onError: (error) => {
        if (isApiError(error, 'VERSION_CONFLICT')) {
          setConflict({ currentVersion: error.currentVersion });
        } else if (isApiError(error, 'EAN_ALREADY_EXISTS')) {
          setError('ean', { type: 'server', message: error.detail });
          setProblem({ title: 'Product could not be saved', messages: [{ label: 'EAN', message: error.detail }] });
        } else if (isApiError(error, 'VALIDATION_FAILED')) {
          const names = new Map(definitions.map((d) => [d.id, d.name]));
          const messages = error.errors.map((fieldError): ValidationMessage => {
            if (fieldError.attributeId !== null) {
              setError(attributeFieldName(fieldError.attributeId), { type: 'server', message: fieldError.message });
              return { label: names.get(fieldError.attributeId) ?? `Attribute #${fieldError.attributeId}`, message: fieldError.message };
            }
            const core = fieldError.field ? CORE_FIELDS[fieldError.field] : undefined;
            if (core) {
              setError(core, { type: 'server', message: fieldError.message });
              return { label: CORE_LABELS[core], message: fieldError.message };
            }
            return { label: null, message: fieldError.message };
          });
          setProblem({ title: error.detail, messages });
        } else {
          setProblem({ title: 'Product could not be saved', messages: [{ label: null, message: errorMessage(error) }] });
        }
      },
    });
  });

  const reloadLatest = async () => {
    setReloading(true);
    try {
      const latest = await onReload();
      if (latest) {
        lastResetFrom.current = latest;
        reset(toFormValues(latest));
      }
      setProblem(null);
      setConflict(null);
      notify('Loaded the latest version', 'info');
    } catch (error) {
      notify(`Reload failed: ${errorMessage(error)}`, 'error');
    } finally {
      setReloading(false);
    }
  };

  return (
    <Box component="form" onSubmit={onSubmit} noValidate aria-label={product ? `Edit ${product.name}` : 'New product'}>
      <Stack spacing={2}>
        <EditorHeader product={product} />

        {problem ? <ValidationErrors title={problem.title} messages={problem.messages} /> : null}

        <Paper sx={{ p: 2.5 }}>
          <Typography variant="h2" component="h2" sx={{ mb: 2 }}>
            General
          </Typography>
          <Box sx={{ display: 'grid', gap: 2, gridTemplateColumns: { xs: '1fr', md: '2fr 1fr' } }}>
            <Controller
              name="name"
              control={control}
              rules={{ validate: (v) => v.trim() !== '' || 'Name is required' }}
              render={({ field, fieldState }) => (
                <TextField {...field} label="Name" required error={Boolean(fieldState.error)} helperText={fieldState.error?.message} fullWidth />
              )}
            />
            <Controller
              name="ean"
              control={control}
              rules={{
                validate: (v) =>
                  v.trim() === '' ? 'EAN is required' : isValidEan(v.trim()) || EAN_RULE_MESSAGE,
              }}
              render={({ field, fieldState }) => (
                <TextField
                  {...field}
                  label="EAN"
                  required
                  error={Boolean(fieldState.error)}
                  helperText={fieldState.error?.message ?? 'GTIN with 8, 12, 13 or 14 digits; leading zeros are kept'}
                  fullWidth
                  slotProps={{ htmlInput: { inputMode: 'numeric', maxLength: 14 } }}
                />
              )}
            />
            <Controller
              name="categoryId"
              control={control}
              rules={{ validate: (v) => v !== null || 'Category is required' }}
              render={({ field, fieldState }) => (
                <CategorySelector
                  value={field.value}
                  onChange={(next) => void requestCategoryChange(next)}
                  onBlur={field.onBlur}
                  required
                  error={Boolean(fieldState.error)}
                  helperText={fieldState.error?.message ?? 'Attributes are inherited from parent categories'}
                />
              )}
            />
            <Controller
              name="status"
              control={control}
              render={({ field, fieldState }) => (
                <FormControl fullWidth error={Boolean(fieldState.error)}>
                  <InputLabel id="product-status-label">Status</InputLabel>
                  <Select
                    labelId="product-status-label"
                    label="Status"
                    value={field.value}
                    onChange={(event) => field.onChange(event.target.value as ProductStatus)}
                    onBlur={field.onBlur}
                  >
                    <MenuItem value="DRAFT">Draft — may be incomplete</MenuItem>
                    <MenuItem value="ACTIVE">Active — all required attributes</MenuItem>
                  </Select>
                  <FormHelperText>{fieldState.error?.message ?? ' '}</FormHelperText>
                </FormControl>
              )}
            />
          </Box>
        </Paper>

        <Paper sx={{ p: 2.5 }}>
          <Typography variant="h2" component="h2" sx={{ mb: 2 }}>
            Attributes
          </Typography>
          {status === 'ACTIVE' && missing.length > 0 ? (
            <Alert severity="warning" role="status" sx={{ mb: 2 }}>
              Active products need every required attribute. Missing: {missing.map((d) => d.name).join(', ')}. Fill them in or save as
              Draft.
            </Alert>
          ) : null}
          {categoryId === null ? (
            <Typography variant="body2" color="text.secondary">
              Choose a category to see its attributes.
            </Typography>
          ) : definitionsQuery.isPending ? (
            <CircularProgress size={24} aria-label="Loading attributes" />
          ) : definitionsQuery.isError ? (
            <ErrorState error={definitionsQuery.error} title="Attributes could not be loaded" onRetry={() => void definitionsQuery.refetch()} />
          ) : (
            <DynamicAttributeForm definitions={definitions} control={control} />
          )}
        </Paper>

        <Paper
          sx={{ p: 1.5, position: 'sticky', bottom: 0, display: 'flex', justifyContent: 'flex-end', gap: 1, zIndex: 1 }}
          elevation={0}
        >
          {formState.isDirty ? (
            <Typography variant="body2" color="text.secondary" sx={{ alignSelf: 'center', mr: 'auto' }}>
              Unsaved changes
            </Typography>
          ) : null}
          <Button component={RouterLink} to="/products">
            Back to list
          </Button>
          <Button
            type="submit"
            variant="contained"
            loading={save.isPending}
            disabled={categoryId !== null && !definitionsQuery.data}
          >
            {product ? 'Save' : 'Create product'}
          </Button>
        </Paper>
      </Stack>

      <ConfirmDialog
        open={pendingCategory !== null}
        title="Change category?"
        confirmLabel="Change category"
        destructive
        onCancel={() => setPendingCategory(null)}
        onConfirm={() => {
          if (pendingCategory) applyCategory(pendingCategory.categoryId, pendingCategory.discarded);
          setPendingCategory(null);
        }}
      >
        <Typography variant="body2" gutterBottom>
          The new category does not have these attributes. These values will be discarded:
        </Typography>
        <Box component="ul" sx={{ m: 0, pl: 2.5 }}>
          {pendingCategory?.discarded.map((d) => (
            <li key={d.id}>
              <Typography variant="body2">{d.name}</Typography>
            </li>
          ))}
        </Box>
      </ConfirmDialog>

      <ConflictDialog
        open={conflict !== null}
        loadedVersion={product?.version}
        currentVersion={conflict?.currentVersion}
        reloading={reloading}
        onReload={() => void reloadLatest()}
        onKeepEditing={() => setConflict(null)}
      />

      <ConfirmDialog
        open={blocker.state === 'blocked'}
        title="Discard unsaved changes?"
        confirmLabel="Discard changes"
        cancelLabel="Stay on page"
        destructive
        onCancel={() => blocker.reset?.()}
        onConfirm={() => blocker.proceed?.()}
      >
        <Typography variant="body2">You have changes that have not been saved. Leaving this page will discard them.</Typography>
      </ConfirmDialog>
    </Box>
  );
}

function EditorHeader({ product }: { product: ProductDetails | null }) {
  return (
    <Box sx={{ display: 'flex', alignItems: 'flex-start', justifyContent: 'space-between', gap: 2, flexWrap: 'wrap' }}>
      <Box>
        <Typography variant="h1">{product ? product.name : 'New product'}</Typography>
        <Typography variant="body2" color="text.secondary">
          {product
            ? `${product.categoryPath} · Last modified ${formatDateTime(product.updatedAt)}`
            : 'New products can be saved as Draft before all required attributes are filled.'}
        </Typography>
      </Box>
      {product ? (
        <Stack direction="row" spacing={1.5} alignItems="center">
          <ProductStatusChip status={product.status} />
          <CompletenessIndicator completeness={product.completeness} />
          <Chip size="small" variant="outlined" label={`Version ${product.version}`} />
        </Stack>
      ) : null}
    </Box>
  );
}
