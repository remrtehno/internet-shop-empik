import { queryOptions, useQuery } from '@tanstack/react-query';
import { apiGet } from '../../shared/api/http';
import type { CategoryAttribute } from '../attribute/types';
import type { Category } from './types';

export const categoryKeys = {
  all: ['categories'] as const,
  attributes: (categoryId: number) => ['categories', categoryId, 'attributes'] as const,
};

export function categoryAttributesQuery(categoryId: number) {
  return queryOptions({
    queryKey: categoryKeys.attributes(categoryId),
    queryFn: ({ signal }) => apiGet<CategoryAttribute[]>(`/categories/${categoryId}/attributes`, undefined, signal),
    staleTime: 5 * 60_000,
  });
}

export function useCategories() {
  return useQuery({
    queryKey: categoryKeys.all,
    queryFn: ({ signal }) => apiGet<Category[]>('/categories', undefined, signal),
    staleTime: 5 * 60_000,
  });
}

export function useCategoryAttributes(categoryId: number | null) {
  return useQuery({ ...categoryAttributesQuery(categoryId ?? 0), enabled: categoryId !== null });
}
