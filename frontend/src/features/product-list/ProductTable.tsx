import {
  Checkbox,
  IconButton,
  Link,
  Skeleton,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  TableSortLabel,
  Tooltip,
} from '@mui/material';
import EditOutlined from '@mui/icons-material/EditOutlined';
import { Link as RouterLink } from 'react-router-dom';
import { CompletenessIndicator } from '../../entities/product/CompletenessIndicator';
import { ProductStatusChip } from '../../entities/product/ProductStatusChip';
import type { ProductListItem, ProductSort } from '../../entities/product/types';
import { VisuallyHidden } from '../../shared/components/VisuallyHidden';
import { formatDateTime } from '../../shared/utils/format';
import type { ProductSelection } from './useProductSelection';

interface ProductTableProps {
  rows: ProductListItem[] | undefined;
  loadingRows: number;
  sort: ProductSort;
  onSortChange: (sort: ProductSort) => void;
  selection: ProductSelection;
  /** Rows still belong to the previous query while the new one loads; selecting them would target the wrong products. */
  selectionDisabled?: boolean;
}

type SortField = 'name' | 'updatedAt';

function SortableHeader({ field, label, sort, onSortChange }: { field: SortField; label: string; sort: ProductSort; onSortChange: (sort: ProductSort) => void }) {
  const [activeField, direction] = sort.split(',') as [SortField, 'asc' | 'desc'];
  const active = activeField === field;
  // A new column starts with the direction users usually want: A→Z for names, newest first for dates.
  const nextSort: ProductSort = active
    ? `${field},${direction === 'asc' ? 'desc' : 'asc'}`
    : field === 'name'
      ? 'name,asc'
      : 'updatedAt,desc';
  return (
    <TableCell sortDirection={active ? direction : false}>
      <TableSortLabel active={active} direction={active ? direction : field === 'name' ? 'asc' : 'desc'} onClick={() => onSortChange(nextSort)}>
        {label}
      </TableSortLabel>
    </TableCell>
  );
}

export function ProductTable({ rows, loadingRows, sort, onSortChange, selection, selectionDisabled = false }: ProductTableProps) {
  const pageRows = rows ?? [];
  return (
    <TableContainer>
      <Table size="small" aria-label="Products">
        <TableHead>
          <TableRow>
            <TableCell padding="checkbox">
              <Checkbox
                checked={selection.isPageSelected(pageRows)}
                indeterminate={selection.isPagePartiallySelected(pageRows)}
                disabled={pageRows.length === 0 || selectionDisabled}
                onChange={() => selection.togglePage(pageRows)}
                slotProps={{ input: { 'aria-label': 'Select all products on this page' } }}
              />
            </TableCell>
            <SortableHeader field="name" label="Name" sort={sort} onSortChange={onSortChange} />
            <TableCell>EAN</TableCell>
            <TableCell>Category</TableCell>
            <TableCell>Status</TableCell>
            <TableCell>Completeness</TableCell>
            <SortableHeader field="updatedAt" label="Last modified" sort={sort} onSortChange={onSortChange} />
            <TableCell align="right">
              <VisuallyHidden>Actions</VisuallyHidden>
            </TableCell>
          </TableRow>
        </TableHead>
        <TableBody>
          {rows === undefined
            ? Array.from({ length: loadingRows }, (_, index) => (
                <TableRow key={index} aria-hidden>
                  {Array.from({ length: 8 }, (__, cell) => (
                    <TableCell key={cell}>
                      <Skeleton variant="text" />
                    </TableCell>
                  ))}
                </TableRow>
              ))
            : rows.map((product) => {
                const selected = selection.isSelected(product.id);
                return (
                  <TableRow key={product.id} hover selected={selected}>
                    <TableCell padding="checkbox">
                      <Checkbox
                        checked={selected}
                        disabled={selection.allMatching || selectionDisabled}
                        onChange={() => selection.toggle(product.id)}
                        slotProps={{ input: { 'aria-label': `Select product ${product.name}` } }}
                      />
                    </TableCell>
                    <TableCell sx={{ fontWeight: 500 }}>
                      <Link component={RouterLink} to={`/products/${product.id}`} underline="hover" color="inherit">
                        {product.name}
                      </Link>
                    </TableCell>
                    <TableCell sx={{ fontFamily: 'monospace' }}>{product.ean}</TableCell>
                    <TableCell sx={{ color: 'text.secondary' }}>{product.categoryPath}</TableCell>
                    <TableCell>
                      <ProductStatusChip status={product.status} />
                    </TableCell>
                    <TableCell>
                      <CompletenessIndicator completeness={product.completeness} />
                    </TableCell>
                    <TableCell sx={{ whiteSpace: 'nowrap' }}>
                      <time dateTime={product.updatedAt}>{formatDateTime(product.updatedAt)}</time>
                    </TableCell>
                    <TableCell align="right">
                      <Tooltip title="Edit" describeChild>
                        <IconButton component={RouterLink} to={`/products/${product.id}`} size="small" aria-label={`Edit ${product.name}`}>
                          <EditOutlined fontSize="small" />
                        </IconButton>
                      </Tooltip>
                    </TableCell>
                  </TableRow>
                );
              })}
        </TableBody>
      </Table>
    </TableContainer>
  );
}
