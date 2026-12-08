import { Alert, Box, Chip, LinearProgress, Stack, Typography } from '@mui/material';
import { formatCount } from '../../shared/utils/format';
import { isRunning, type BulkJob, type BulkJobStatus } from './api';

const STATUS_CHIP: Record<BulkJobStatus, { label: string; color: 'default' | 'info' | 'success' | 'error' }> = {
  PENDING: { label: 'Pending', color: 'default' },
  RUNNING: { label: 'Running', color: 'info' },
  COMPLETED: { label: 'Completed', color: 'success' },
  FAILED: { label: 'Failed', color: 'error' },
};

export function BulkJobStatusChip({ status }: { status: BulkJobStatus }) {
  const { label, color } = STATUS_CHIP[status];
  return <Chip size="small" label={label} color={color} variant={status === 'PENDING' ? 'outlined' : 'filled'} />;
}

export function BulkJobProgress({ job }: { job: BulkJob }) {
  const percent = job.totalCount === 0 ? 100 : Math.round((job.processedCount / job.totalCount) * 100);
  const counters = [
    { label: 'Updated', value: job.updatedCount, color: 'success.main' },
    { label: 'Skipped', value: job.skippedCount, color: 'warning.main' },
    { label: 'Failed', value: job.failedCount, color: 'error.main' },
    { label: 'Conflicts', value: job.conflictCount, color: 'secondary.main' },
  ];

  return (
    <Stack spacing={2}>
      <Box>
        <Box sx={{ display: 'flex', justifyContent: 'space-between', mb: 0.5 }}>
          <Typography variant="body2" id={`bulk-job-${job.id}-progress-label`}>
            Processed {formatCount(job.processedCount)} of {formatCount(job.totalCount)} products
          </Typography>
          <Typography variant="body2" color="text.secondary">
            {percent}%
          </Typography>
        </Box>
        <LinearProgress
          variant={job.status === 'PENDING' ? 'indeterminate' : 'determinate'}
          value={percent}
          color={job.status === 'FAILED' ? 'error' : job.status === 'COMPLETED' ? 'success' : 'primary'}
          sx={{ height: 8, borderRadius: 4 }}
          aria-labelledby={`bulk-job-${job.id}-progress-label`}
        />
      </Box>
      <Box component="dl" sx={{ display: 'grid', gridTemplateColumns: 'repeat(4, minmax(0, 1fr))', gap: 2, m: 0 }}>
        {counters.map((counter) => (
          <Box key={counter.label} sx={{ borderLeft: 3, borderColor: counter.color, pl: 1.5 }}>
            <Typography component="dt" variant="body2" color="text.secondary">
              {counter.label}
            </Typography>
            <Typography component="dd" variant="h2" sx={{ m: 0, fontVariantNumeric: 'tabular-nums' }}>
              {formatCount(counter.value)}
            </Typography>
          </Box>
        ))}
      </Box>
      {job.status === 'FAILED' ? (
        <Alert severity="error">The job stopped: {job.errorMessage ?? 'unexpected error'}. Products processed before the failure keep their changes.</Alert>
      ) : null}
      {isRunning(job.status) ? (
        <Typography variant="body2" color="text.secondary" aria-live="polite">
          The update runs in the background. You can leave this page and come back later.
        </Typography>
      ) : null}
    </Stack>
  );
}
