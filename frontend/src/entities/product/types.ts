import type { AttributeValue } from '../attribute/types';
import type { DictionaryValue } from '../dictionary/types';

export type ProductStatus = 'DRAFT' | 'ACTIVE';

export const PRODUCT_STATUSES: readonly ProductStatus[] = ['DRAFT', 'ACTIVE'];

export interface Completeness {
  filled: number;
  total: number;
}

export interface ProductListItem {
  id: number;
  name: string;
  ean: string;
  categoryId: number;
  categoryPath: string;
  status: ProductStatus;
  completeness: Completeness;
  updatedAt: string;
}

export interface ProductAttributeValues {
  attributeId: number;
  values: AttributeValue[];
  dictionaryValues?: DictionaryValue[];
}

export interface ProductDetails {
  id: number;
  name: string;
  ean: string;
  categoryId: number;
  categoryPath: string;
  status: ProductStatus;
  version: number;
  createdAt: string;
  updatedAt: string;
  completeness: Completeness;
  attributes: ProductAttributeValues[];
}

export interface ProductWriteRequest {
  name: string;
  ean: string;
  categoryId: number;
  status: ProductStatus;
  version?: number;
  attributes: { attributeId: number; values: AttributeValue[] }[];
}

/** Filter model shared by the product list and filter-based bulk selection. */
export interface ProductFilters {
  search?: string;
  categoryId?: number;
  status?: ProductStatus;
  attributeId?: number;
  dictionaryValueId?: number;
}

export const SORT_OPTIONS = ['updatedAt,desc', 'updatedAt,asc', 'name,asc', 'name,desc'] as const;
export type ProductSort = (typeof SORT_OPTIONS)[number];
export const DEFAULT_SORT: ProductSort = 'updatedAt,desc';

export interface ProductListParams extends ProductFilters {
  sort: ProductSort;
  page: number;
  size: number;
}
