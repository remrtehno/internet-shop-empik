import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { apiGet, apiPost } from '../../shared/api/http';
import type { Slice } from '../../shared/api/types';
import type { DictionaryValue } from './types';

export const DICTIONARY_PAGE_SIZE = 20;

export const dictionaryKeys = {
  all: (dictionaryId: number) => ['dictionaries', dictionaryId] as const,
  search: (dictionaryId: number, query: string) => ['dictionaries', dictionaryId, 'search', query] as const,
  byIds: (dictionaryId: number, ids: readonly number[]) => ['dictionaries', dictionaryId, 'ids', ids.join(',')] as const,
};

export function useDictionarySearch(dictionaryId: number | null, query: string, enabled: boolean) {
  return useInfiniteQuery({
    queryKey: dictionaryKeys.search(dictionaryId ?? 0, query),
    queryFn: ({ pageParam, signal }) =>
      apiGet<Slice<DictionaryValue>>(
        `/dictionaries/${dictionaryId}/values`,
        { query, page: pageParam, size: DICTIONARY_PAGE_SIZE },
        signal,
      ),
    initialPageParam: 0,
    getNextPageParam: (last) => (last.hasNext ? last.page + 1 : undefined),
    enabled: enabled && dictionaryId !== null,
    staleTime: 60_000,
  });
}

/** Resolves labels for already selected value ids (e.g. a dictionary filter restored from the URL). */
export function useDictionaryValuesByIds(dictionaryId: number | null, ids: readonly number[]) {
  return useQuery({
    queryKey: dictionaryKeys.byIds(dictionaryId ?? 0, ids),
    queryFn: ({ signal }) =>
      apiGet<Slice<DictionaryValue>>(`/dictionaries/${dictionaryId}/values`, { ids: ids.join(',') }, signal),
    enabled: dictionaryId !== null && ids.length > 0,
    staleTime: 5 * 60_000,
    select: (slice) => slice.items,
  });
}

export function useCreateDictionaryValue(dictionaryId: number) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (value: string) => apiPost<DictionaryValue>(`/dictionaries/${dictionaryId}/values`, { value }),
    onSettled: () => queryClient.invalidateQueries({ queryKey: dictionaryKeys.all(dictionaryId) }),
  });
}
