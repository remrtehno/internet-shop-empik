import {
  Box,
  Button,
  Chip,
  CircularProgress,
  Link,
  Paper,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TablePagination,
  TableRow,
  Typography,
} from '@mui/material';
import { useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef, useState } from 'react';
import { Link as RouterLink, useParams } from 'react-router-dom';
import { useAttributes } from '../../entities/attribute/api';
import { productKeys } from '../../entities/product/api';
import { isApiError } from '../../shared/api/ApiError';
import { ErrorState } from '../../shared/components/ErrorState';
import { NotFoundPage } from '../../shared/components/NotFoundPage';
import { formatDateTime } from '../../shared/utils/format';
import { bulkJobKeys, isRunning, useBulkJob, useBulkJobProblems, type BulkItemStatus, type BulkJob } from './api';
import { BulkJobProgress, BulkJobStatusChip } from './BulkJobProgress';

const PROBLEM_PAGE_SIZE = 25;

export function BulkJobPage() {
  const { id } = useParams();
  if (!id || !/^\d{1,15}$/.test(id)) return <NotFoundPage message="This bulk job does not exist." />;
  return <BulkJobView key={id} jobId={Number(id)} />;
}

function BulkJobView({ jobId }: { jobId: number }) {
  const job = useBulkJob(jobId);
  const queryClient = useQueryClient();
  const finishedHandled = useRef(false);
  const status = job.data?.status;

  // Products changed in the background: refresh product lists/details and the final problem list once done.
  useEffect(() => {
    if (status && !isRunning(status) && !finishedHandled.current) {
      finishedHandled.current = true;
      void queryClient.invalidateQueries({ queryKey: productKeys.all });
      void queryClient.invalidateQueries({ queryKey: bulkJobKeys.problems(jobId) });
    }
  }, [status, jobId, queryClient]);

  if (job.isPending) {
    return (
      <Box sx={{ display: 'flex', justifyContent: 'center', py: 8 }}>
        <CircularProgress aria-label="Loading bulk job" />
      </Box>
    );
  }
  if (job.isError) {
    return isApiError(job.error) && job.error.status === 404 ? (
      <NotFoundPage message="This bulk job does not exist." />
    ) : (
      <ErrorState error={job.error} title="Bulk job could not be loaded" onRetry={() => void job.refetch()} />
    );
  }

  return (
    <Stack spacing={2}>
      <JobHeader job={job.data} />
      <Paper sx={{ p: 2.5 }}>
        <BulkJobProgress job={job.data} />
      </Paper>
      <ProblemItems job={job.data} />
    </Stack>
  );
}

function JobHeader({ job }: { job: BulkJob }) {
  const { data: attributes } = useAttributes();
  const attributeName = attributes?.find((a) => a.id === job.attributeId)?.name ?? `#${job.attributeId}`;
  return (
    <Box sx={{ display: 'flex', alignItems: 'flex-start', justifyContent: 'space-between', gap: 2, flexWrap: 'wrap' }}>
      <Box>
        <Stack direction="row" spacing={1.5} alignItems="center">
          <Typography variant="h1">Bulk update #{job.id}</Typography>
          <BulkJobStatusChip status={job.status} />
        </Stack>
        <Typography variant="body2" color="text.secondary">
          Attribute {attributeName} · {job.selectionMode === 'FILTER' ? 'Products matching filters' : 'Selected products'} · Started{' '}
          {formatDateTime(job.startedAt ?? job.createdAt)}
          {job.finishedAt ? ` · Finished ${formatDateTime(job.finishedAt)}` : ''}
        </Typography>
      </Box>
      <Button component={RouterLink} to="/products">
        Back to products
      </Button>
    </Box>
  );
}

const OUTCOME_COLORS: Record<BulkItemStatus, 'default' | 'warning' | 'error' | 'secondary' | 'success'> = {
  PENDING: 'default',
  UPDATED: 'success',
  SKIPPED: 'warning',
  FAILED: 'error',
  CONFLICT: 'secondary',
};

function ProblemItems({ job }: { job: BulkJob }) {
  const [page, setPage] = useState(0);
  const running = isRunning(job.status);
  const problems = useBulkJobProblems(job.id, page, PROBLEM_PAGE_SIZE, running);
  const problemCount = job.skippedCount + job.failedCount + job.conflictCount;

  return (
    <Paper>
      <Box sx={{ px: 2.5, pt: 2, pb: 1 }}>
        <Typography variant="h2" component="h2">
          Products that were not updated
        </Typography>
        <Typography variant="body2" color="text.secondary">
          Skipped, failed and conflicting products with the reason. Conflicts mean the product changed after the job was created.
        </Typography>
      </Box>
      {problems.isError ? (
        <Box sx={{ p: 2 }}>
          <ErrorState error={problems.error} title="Problems could not be loaded" onRetry={() => void problems.refetch()} />
        </Box>
      ) : problems.isPending ? (
        <Box sx={{ p: 3 }}>
          <CircularProgress size={24} aria-label="Loading problems" />
        </Box>
      ) : problems.data.items.length === 0 ? (
        <Typography sx={{ px: 2.5, pb: 3 }} color="text.secondary" role="status">
          {running ? 'No problems so far.' : problemCount === 0 ? 'No problems — every product was updated.' : 'No problems on this page.'}
        </Typography>
      ) : (
        <>
          <TableContainer>
            <Table size="small" aria-label="Products that were not updated">
              <TableHead>
                <TableRow>
                  <TableCell>Product</TableCell>
                  <TableCell>EAN</TableCell>
                  <TableCell>Outcome</TableCell>
                  <TableCell>Error code</TableCell>
                  <TableCell>Message</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {problems.data.items.map((item) => (
                  <TableRow key={item.productId} hover>
                    <TableCell>
                      <Link component={RouterLink} to={`/products/${item.productId}`} underline="hover">
                        {item.productName ?? `Product #${item.productId}`}
                      </Link>
                    </TableCell>
                    <TableCell sx={{ fontFamily: 'monospace' }}>{item.ean ?? '—'}</TableCell>
                    <TableCell>
                      <Chip size="small" label={item.status} color={OUTCOME_COLORS[item.status]} variant="outlined" />
                    </TableCell>
                    <TableCell sx={{ fontFamily: 'monospace', fontSize: '0.8rem' }}>{item.errorCode ?? '—'}</TableCell>
                    <TableCell>{item.message ?? '—'}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>
          <TablePagination
            component="div"
            count={problems.data.totalElements}
            page={page}
            rowsPerPage={PROBLEM_PAGE_SIZE}
            rowsPerPageOptions={[PROBLEM_PAGE_SIZE]}
            onPageChange={(_, next) => setPage(next)}
          />
        </>
      )}
    </Paper>
  );
}
