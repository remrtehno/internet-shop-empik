import { useQuery } from '@tanstack/react-query';
import { apiGet } from '../../shared/api/http';
import type { AttributeDefinition, AttributeType } from './types';

export const attributeKeys = {
  list: (type?: AttributeType) => ['attributes', type ?? 'ALL'] as const,
};

export function fetchAttributes(type?: AttributeType, signal?: AbortSignal): Promise<AttributeDefinition[]> {
  return apiGet<AttributeDefinition[]>('/attributes', { type }, signal);
}

export function useAttributes(type?: AttributeType) {
  return useQuery({
    queryKey: attributeKeys.list(type),
    queryFn: ({ signal }) => fetchAttributes(type, signal),
    staleTime: 5 * 60_000,
  });
}
