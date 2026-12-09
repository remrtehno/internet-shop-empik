import { Alert, Box, Button, LinearProgress, Paper, Stack, TablePagination, Typography } from '@mui/material';
import AddIcon from '@mui/icons-material/Add';
import { useMemo, useState } from 'react';
import { Link as RouterLink } from 'react-router-dom';
import { useProducts } from '../../entities/product/api';
import { ErrorState } from '../../shared/components/ErrorState';
import { formatCount } from '../../shared/utils/format';
import { BulkUpdateDialog } from '../bulk-update/BulkUpdateDialog';
import { filtersOf, hasActiveFilters, PAGE_SIZE_OPTIONS, useProductListUrlState } from './listUrlState';
import { ProductFilters } from './ProductFilters';
import { ProductTable } from './ProductTable';
import { SelectionBar } from './SelectionBar';
import { useProductSelection } from './useProductSelection';

export function ProductListPage() {
  const { params, updateFilters, clearFilters, setSort, setPage, setSize } = useProductListUrlState();
  const filters = useMemo(() => filtersOf(params), [params]);
  const products = useProducts(params);
  const selection = useProductSelection(filters);
  const [bulkOpen, setBulkOpen] = useState(false);

  const data = products.data;
  const rows = data?.items;
  const showingPreviousQuery = products.isPlaceholderData;
  const filtered = hasActiveFilters(filters);

  return (
    <Stack spacing={2}>
      <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 2 }}>
        <Box>
          <Typography variant="h1">Products</Typography>
          <Typography variant="body2" color="text.secondary" aria-live="polite">
            {data ? `${formatCount(data.totalElements)} ${filtered ? 'matching' : 'in catalog'}` : '\u00a0'}
          </Typography>
        </Box>
        <Button component={RouterLink} to="/products/new" variant="contained" startIcon={<AddIcon />}>
          New product
        </Button>
      </Box>

      <Paper sx={{ p: 2 }}>
        <ProductFilters filters={filters} onChange={updateFilters} onClear={clearFilters} />
      </Paper>

      {selection.clearedByFilterChange ? (
        <Alert severity="info" onClose={selection.dismissClearedNotice}>
          Selection cleared because the filters changed.
        </Alert>
      ) : null}

      <Paper sx={{ overflow: 'hidden' }}>
        <SelectionBar
          selection={selection}
          pageRows={showingPreviousQuery ? [] : (rows ?? [])}
          totalElements={showingPreviousQuery ? 0 : (data?.totalElements ?? 0)}
          onBulkUpdate={() => setBulkOpen(true)}
        />
        <Box sx={{ height: 4 }}>{products.isFetching && rows ? <LinearProgress aria-label="Refreshing products" /> : null}</Box>

        {products.isError && !rows ? (
          <Box sx={{ p: 2 }}>
            <ErrorState error={products.error} title="Products could not be loaded" onRetry={() => void products.refetch()} />
          </Box>
        ) : (
          <>
            {products.isError ? (
              <Box sx={{ px: 2 }}>
                <ErrorState error={products.error} title="Products could not be refreshed" onRetry={() => void products.refetch()} />
              </Box>
            ) : null}
            <ProductTable rows={rows} loadingRows={Math.min(params.size, 10)} sort={params.sort} onSortChange={setSort} selection={selection} selectionDisabled={showingPreviousQuery} />
            {rows && rows.length === 0 ? (
              <EmptyState
                pageOutOfRange={data !== undefined && data.totalElements > 0}
                filtered={filtered}
                onClearFilters={clearFilters}
                onFirstPage={() => setPage(0)}
              />
            ) : null}
            <TablePagination
              component="div"
              count={data?.totalElements ?? 0}
              page={data && data.totalElements > 0 ? Math.min(params.page, Math.max(data.totalPages - 1, 0)) : 0}
              rowsPerPage={params.size}
              rowsPerPageOptions={[...PAGE_SIZE_OPTIONS]}
              onPageChange={(_, page) => setPage(page)}
              onRowsPerPageChange={(event) => setSize(Number(event.target.value))}
            />
          </>
        )}
      </Paper>

      {bulkOpen && selection.target ? <BulkUpdateDialog target={selection.target} onClose={() => setBulkOpen(false)} /> : null}
    </Stack>
  );
}

interface EmptyStateProps {
  pageOutOfRange: boolean;
  filtered: boolean;
  onClearFilters: () => void;
  onFirstPage: () => void;
}

function EmptyState({ pageOutOfRange, filtered, onClearFilters, onFirstPage }: EmptyStateProps) {
  return (
    <Stack spacing={1.5} alignItems="center" sx={{ py: 6, textAlign: 'center' }} role="status">
      {pageOutOfRange ? (
        <>
          <Typography variant="h3">This page is past the end of the results</Typography>
          <Button variant="outlined" onClick={onFirstPage}>
            Go to first page
          </Button>
        </>
      ) : filtered ? (
        <>
          <Typography variant="h3">No products match your filters</Typography>
          <Typography variant="body2" color="text.secondary">
            Try a broader search or remove some filters.
          </Typography>
          <Button variant="outlined" onClick={onClearFilters}>
            Clear filters
          </Button>
        </>
      ) : (
        <>
          <Typography variant="h3">No products yet</Typography>
          <Button component={RouterLink} to="/products/new" variant="contained" startIcon={<AddIcon />}>
            Create the first product
          </Button>
        </>
      )}
    </Stack>
  );
}
