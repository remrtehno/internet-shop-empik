import { useCallback, useEffect, useMemo } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import {
  DEFAULT_SORT,
  PRODUCT_STATUSES,
  SORT_OPTIONS,
  type ProductFilters,
  type ProductListParams,
  type ProductSort,
  type ProductStatus,
} from '../../entities/product/types';

export const PAGE_SIZE_OPTIONS = [10, 25, 50, 100] as const;
export const DEFAULT_PAGE_SIZE = 25;
const MAX_PAGE = 10_000;
const MAX_SEARCH_LENGTH = 200;

function positiveInt(raw: string | null): number | undefined {
  if (raw === null || !/^\d{1,15}$/.test(raw)) return undefined;
  const value = Number(raw);
  return value > 0 ? value : undefined;
}

/** Parses list state from the URL, dropping anything invalid instead of forwarding it to the API. */
export function parseListParams(searchParams: URLSearchParams): ProductListParams {
  const params: ProductListParams = { sort: DEFAULT_SORT, page: 0, size: DEFAULT_PAGE_SIZE };

  const search = searchParams.get('search')?.trim().slice(0, MAX_SEARCH_LENGTH);
  if (search) params.search = search;

  const categoryId = positiveInt(searchParams.get('categoryId'));
  if (categoryId !== undefined) params.categoryId = categoryId;

  const status = searchParams.get('status');
  if (PRODUCT_STATUSES.includes(status as ProductStatus)) params.status = status as ProductStatus;

  const attributeId = positiveInt(searchParams.get('attributeId'));
  const dictionaryValueId = positiveInt(searchParams.get('dictionaryValueId'));
  if (attributeId !== undefined && dictionaryValueId !== undefined) {
    params.attributeId = attributeId;
    params.dictionaryValueId = dictionaryValueId;
  }

  const sort = searchParams.get('sort');
  if (SORT_OPTIONS.includes(sort as ProductSort)) params.sort = sort as ProductSort;

  const page = searchParams.get('page');
  if (page !== null && /^\d{1,5}$/.test(page)) params.page = Math.min(Number(page), MAX_PAGE);

  const size = Number(searchParams.get('size'));
  if ((PAGE_SIZE_OPTIONS as readonly number[]).includes(size)) params.size = size;

  return params;
}

/** Canonical query string; sort and pagination are always explicit so shared links are self-describing. */
export function toQueryString(params: ProductListParams): string {
  const result = new URLSearchParams();
  if (params.search) result.set('search', params.search);
  if (params.categoryId !== undefined) result.set('categoryId', String(params.categoryId));
  if (params.status) result.set('status', params.status);
  if (params.attributeId !== undefined && params.dictionaryValueId !== undefined) {
    result.set('attributeId', String(params.attributeId));
    result.set('dictionaryValueId', String(params.dictionaryValueId));
  }
  result.set('sort', params.sort);
  result.set('page', String(params.page));
  result.set('size', String(params.size));
  return result.toString().replace(/%2C/g, ',');
}

export function filtersOf(params: ProductListParams): ProductFilters {
  const { search, categoryId, status, attributeId, dictionaryValueId } = params;
  const filters: ProductFilters = {};
  if (search) filters.search = search;
  if (categoryId !== undefined) filters.categoryId = categoryId;
  if (status) filters.status = status;
  if (attributeId !== undefined && dictionaryValueId !== undefined) {
    filters.attributeId = attributeId;
    filters.dictionaryValueId = dictionaryValueId;
  }
  return filters;
}

export function hasActiveFilters(filters: ProductFilters): boolean {
  return Object.keys(filters).length > 0;
}

/** Stable identity of a filter set; selection is scoped to it. */
export function filterKey(filters: ProductFilters): string {
  const { search, categoryId, status, attributeId, dictionaryValueId } = filters;
  return JSON.stringify([search ?? null, categoryId ?? null, status ?? null, attributeId ?? null, dictionaryValueId ?? null]);
}

export type FilterPatch = { [K in keyof ProductFilters]?: ProductFilters[K] | undefined };

export function useProductListUrlState() {
  const { search: rawSearch } = useLocation();
  const navigate = useNavigate();
  const params = useMemo(() => parseListParams(new URLSearchParams(rawSearch)), [rawSearch]);

  // Replace malformed or non-canonical URLs (unknown sort, negative page, ...) with the sanitized form.
  useEffect(() => {
    const canonical = toQueryString(params);
    if (canonical !== rawSearch.replace(/^\?/, '')) void navigate({ search: canonical }, { replace: true });
  }, [params, rawSearch, navigate]);

  const update = useCallback(
    (next: (current: ProductListParams) => ProductListParams, replace = false) => {
      void navigate({ search: toQueryString(next(params)) }, { replace });
    },
    [navigate, params],
  );

  const updateFilters = useCallback(
    (patch: FilterPatch, options?: { replace?: boolean }) =>
      update((current) => {
        const next: ProductListParams = { ...current, ...patch, page: 0 };
        for (const key of Object.keys(patch) as (keyof ProductFilters)[]) {
          if (patch[key] === undefined) delete next[key];
        }
        return next;
      }, options?.replace),
    [update],
  );

  const clearFilters = useCallback(
    () => update((current) => ({ sort: current.sort, page: 0, size: current.size })),
    [update],
  );
  const setSort = useCallback((sort: ProductSort) => update((current) => ({ ...current, sort, page: 0 })), [update]);
  const setPage = useCallback((page: number) => update((current) => ({ ...current, page })), [update]);
  const setSize = useCallback((size: number) => update((current) => ({ ...current, size, page: 0 })), [update]);

  return { params, updateFilters, clearFilters, setSort, setPage, setSize };
}
