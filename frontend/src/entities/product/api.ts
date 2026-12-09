import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { apiGet, apiPost, apiPut } from '../../shared/api/http';
import type { Page } from '../../shared/api/types';
import type { ProductDetails, ProductListItem, ProductListParams, ProductWriteRequest } from './types';

export const productKeys = {
  all: ['products'] as const,
  lists: () => ['products', 'list'] as const,
  list: (params: ProductListParams) => ['products', 'list', params] as const,
  detail: (id: number) => ['products', 'detail', id] as const,
};

export function useProducts(params: ProductListParams) {
  return useQuery({
    queryKey: productKeys.list(params),
    queryFn: ({ signal }) => apiGet<Page<ProductListItem>>('/products', { ...params }, signal),
    placeholderData: keepPreviousData,
  });
}

export function useProduct(id: number | null) {
  return useQuery({
    queryKey: productKeys.detail(id ?? 0),
    queryFn: ({ signal }) => apiGet<ProductDetails>(`/products/${id}`, undefined, signal),
    enabled: id !== null,
    // The editor resets the form only when this data changes, so avoid background refetches mid-edit, but always
    // refetch when the editor opens: bulk jobs and other users change products without touching this cache.
    refetchOnWindowFocus: false,
    refetchOnMount: 'always',
    staleTime: Infinity,
  });
}

export function useSaveProduct(id: number | null) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: ProductWriteRequest) =>
      id === null ? apiPost<ProductDetails>('/products', body) : apiPut<ProductDetails>(`/products/${id}`, body),
    onSuccess: (saved) => {
      queryClient.setQueryData(productKeys.detail(saved.id), saved);
      void queryClient.invalidateQueries({ queryKey: productKeys.lists() });
    },
  });
}
