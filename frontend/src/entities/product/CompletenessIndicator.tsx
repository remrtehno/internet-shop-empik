import { Box, LinearProgress, Tooltip, Typography } from '@mui/material';
import type { Completeness } from './types';

export function CompletenessIndicator({ completeness }: { completeness: Completeness }) {
  const { filled, total } = completeness;
  const complete = filled >= total;
  const percent = total === 0 ? 100 : Math.round((filled / total) * 100);
  const description =
    total === 0
      ? 'No required attributes in this category'
      : `${filled} of ${total} required attributes filled`;

  return (
    <Tooltip title={description}>
      <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, minWidth: 96 }}>
        <Typography variant="body2" sx={{ minWidth: 32, fontVariantNumeric: 'tabular-nums' }}>
          {filled}/{total}
        </Typography>
        <LinearProgress
          variant="determinate"
          value={percent}
          color={complete ? 'success' : 'warning'}
          sx={{ flex: 1, height: 6, borderRadius: 3 }}
          aria-hidden
        />
      </Box>
    </Tooltip>
  );
}
