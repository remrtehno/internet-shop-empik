import { useQuery } from '@tanstack/react-query';
import { apiGet } from '../../shared/api/http';
import type { CategoryAttribute } from '../attribute/types';
import type { Category } from './types';

export const categoryKeys = {
  all: ['categories'] as const,
  attributes: (categoryId: number) => ['categories', categoryId, 'attributes'] as const,
};

export function fetchCategoryAttributes(categoryId: number, signal?: AbortSignal): Promise<CategoryAttribute[]> {
  return apiGet<CategoryAttribute[]>(`/categories/${categoryId}/attributes`, undefined, signal);
}

export function useCategories() {
  return useQuery({
    queryKey: categoryKeys.all,
    queryFn: ({ signal }) => apiGet<Category[]>('/categories', undefined, signal),
    staleTime: 5 * 60_000,
  });
}

export function useCategoryAttributes(categoryId: number | null) {
  return useQuery({
    queryKey: categoryKeys.attributes(categoryId ?? 0),
    queryFn: ({ signal }) => fetchCategoryAttributes(categoryId as number, signal),
    enabled: categoryId !== null,
    staleTime: 5 * 60_000,
  });
}
