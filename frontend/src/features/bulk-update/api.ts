import { keepPreviousData, useMutation, useQuery } from '@tanstack/react-query';
import type { AttributeValue } from '../../entities/attribute/types';
import type { ProductFilters } from '../../entities/product/types';
import { apiGet, apiPost } from '../../shared/api/http';
import type { Page } from '../../shared/api/types';

export type BulkJobStatus = 'PENDING' | 'RUNNING' | 'COMPLETED' | 'FAILED';
export type BulkItemStatus = 'PENDING' | 'UPDATED' | 'SKIPPED' | 'FAILED' | 'CONFLICT';

export interface BulkJob {
  id: number;
  status: BulkJobStatus;
  attributeId: number;
  selectionMode: 'IDS' | 'FILTER';
  totalCount: number;
  processedCount: number;
  updatedCount: number;
  skippedCount: number;
  failedCount: number;
  conflictCount: number;
  errorMessage: string | null;
  createdAt: string;
  startedAt: string | null;
  finishedAt: string | null;
}

export interface BulkJobItem {
  productId: number;
  productName: string | null;
  ean: string | null;
  status: BulkItemStatus;
  errorCode: string | null;
  message: string | null;
}

/** What a bulk operation will target: explicit ids, or every product matching a filter snapshot. */
export type BulkTarget =
  | { mode: 'IDS'; productIds: number[] }
  | { mode: 'FILTER'; filters: ProductFilters; totalCount: number };

export interface BulkJobRequest {
  selection: { mode: 'IDS'; productIds: number[] } | { mode: 'FILTER'; filters: ProductFilters };
  attributeId: number;
  values: AttributeValue[];
}

export const POLL_INTERVAL_MS = 1000;

export const bulkJobKeys = {
  job: (id: number) => ['bulk-jobs', id] as const,
  problems: (id: number) => ['bulk-jobs', id, 'items', 'PROBLEMS'] as const,
  problemsPage: (id: number, page: number, size: number) => ['bulk-jobs', id, 'items', 'PROBLEMS', page, size] as const,
};

export const isRunning = (status: BulkJobStatus | undefined) => status === 'PENDING' || status === 'RUNNING';

export function useCreateBulkJob() {
  return useMutation({ mutationFn: (request: BulkJobRequest) => apiPost<BulkJob>('/bulk-jobs', request) });
}

export function useBulkJob(id: number) {
  return useQuery({
    queryKey: bulkJobKeys.job(id),
    queryFn: ({ signal }) => apiGet<BulkJob>(`/bulk-jobs/${id}`, undefined, signal),
    refetchInterval: (query) => (isRunning(query.state.data?.status) ? POLL_INTERVAL_MS : false),
    staleTime: 0,
  });
}

export function useBulkJobProblems(id: number, page: number, size: number, live: boolean) {
  return useQuery({
    queryKey: bulkJobKeys.problemsPage(id, page, size),
    queryFn: ({ signal }) =>
      apiGet<Page<BulkJobItem>>(`/bulk-jobs/${id}/items`, { outcome: 'PROBLEMS', page, size }, signal),
    placeholderData: keepPreviousData,
    refetchInterval: live ? POLL_INTERVAL_MS * 2 : false,
  });
}
