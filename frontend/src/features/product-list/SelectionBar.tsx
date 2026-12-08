import { Box, Button, Typography } from '@mui/material';
import EditAttributesOutlined from '@mui/icons-material/EditAttributesOutlined';
import type { ProductListItem } from '../../entities/product/types';
import { formatCount, pluralize } from '../../shared/utils/format';
import type { ProductSelection } from './useProductSelection';

interface SelectionBarProps {
  selection: ProductSelection;
  pageRows: ProductListItem[];
  totalElements: number;
  onBulkUpdate: () => void;
}

export function SelectionBar({ selection, pageRows, totalElements, onBulkUpdate }: SelectionBarProps) {
  const pageSelected = selection.isPageSelected(pageRows);
  const canSelectAllMatching = pageSelected && !selection.allMatching && totalElements > pageRows.length;

  return (
    <Box
      role="region"
      aria-label="Selection"
      sx={{
        display: 'flex',
        alignItems: 'center',
        flexWrap: 'wrap',
        gap: 1.5,
        px: 2,
        py: 1,
        minHeight: 52,
        bgcolor: selection.count > 0 ? 'action.selected' : 'transparent',
        borderBottom: 1,
        borderColor: 'divider',
      }}
    >
      <Typography variant="body2" fontWeight={selection.count > 0 ? 600 : 400} aria-live="polite">
        {selection.allMatching
          ? `All ${pluralize(selection.count, 'matching product')} selected`
          : selection.count > 0
            ? `${pluralize(selection.count, 'product')} selected`
            : 'No products selected'}
      </Typography>

      {canSelectAllMatching ? (
        <Typography variant="body2" component="span">
          All {formatCount(pageRows.length)} on this page selected.{' '}
          <Button size="small" onClick={() => selection.selectAllMatching(totalElements)}>
            Select all {formatCount(totalElements)} matching products
          </Button>
        </Typography>
      ) : null}

      <Box sx={{ flex: 1 }} />
      {selection.count > 0 ? (
        <>
          <Button size="small" onClick={selection.clear}>
            Clear selection
          </Button>
          <Button size="small" variant="contained" startIcon={<EditAttributesOutlined />} onClick={onBulkUpdate}>
            Bulk update
          </Button>
        </>
      ) : null}
    </Box>
  );
}
