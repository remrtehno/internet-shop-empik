import type { AttributeDefinition, CategoryAttribute } from '../entities/attribute/types';
import type { Category } from '../entities/category/types';
import type { ProductDetails, ProductListItem } from '../entities/product/types';
import type { Page } from '../shared/api/types';

export const categories: Category[] = [
  { id: 1, name: 'Books', parentId: null, path: 'Books', depth: 0 },
  { id: 3, name: 'Fiction', parentId: 1, path: 'Books / Fiction', depth: 1 },
  { id: 7, name: 'Fantasy', parentId: 3, path: 'Books / Fiction / Fantasy', depth: 2 },
  { id: 20, name: 'Toys', parentId: null, path: 'Toys', depth: 0 },
];

export const bookAttributes: CategoryAttribute[] = [
  { id: 1, code: 'author', name: 'Author', type: 'TEXT', multiValued: true, dictionaryId: null, required: true, inherited: true },
  { id: 3, code: 'pages', name: 'Pages', type: 'NUMBER', multiValued: false, dictionaryId: null, required: true, inherited: false },
  { id: 2, code: 'publisher', name: 'Publisher', type: 'DICTIONARY', multiValued: false, dictionaryId: 11, required: false, inherited: false },
  { id: 4, code: 'hardcover', name: 'Hardcover', type: 'BOOLEAN', multiValued: false, dictionaryId: null, required: false, inherited: false },
  { id: 5, code: 'subtitle', name: 'Subtitle', type: 'TEXT', multiValued: false, dictionaryId: null, required: false, inherited: false },
];

export const toyAttributes: CategoryAttribute[] = [
  { id: 4, code: 'hardcover', name: 'Hardcover', type: 'BOOLEAN', multiValued: false, dictionaryId: null, required: false, inherited: false },
  { id: 9, code: 'age', name: 'Minimum age', type: 'NUMBER', multiValued: false, dictionaryId: null, required: true, inherited: false },
];

export const dictionaryAttributes: AttributeDefinition[] = [
  { id: 2, code: 'publisher', name: 'Publisher', type: 'DICTIONARY', multiValued: false, dictionaryId: 11, dictionaryName: 'Publishers' },
  { id: 6, code: 'genre', name: 'Genre', type: 'DICTIONARY', multiValued: true, dictionaryId: 12, dictionaryName: 'Genres' },
];

export const allAttributes: AttributeDefinition[] = [
  { id: 1, code: 'author', name: 'Author', type: 'TEXT', multiValued: true, dictionaryId: null },
  { id: 4, code: 'hardcover', name: 'Hardcover', type: 'BOOLEAN', multiValued: false, dictionaryId: null },
  ...dictionaryAttributes,
];

export function productRow(id: number, overrides: Partial<ProductListItem> = {}): ProductListItem {
  return {
    id,
    name: `Product ${id}`,
    ean: `40000000${String(id).padStart(5, '0')}`,
    categoryId: 7,
    categoryPath: 'Books / Fiction / Fantasy',
    status: 'DRAFT',
    completeness: { filled: 1, total: 2 },
    updatedAt: '2026-12-08T21:35:31.735123Z',
    ...overrides,
  };
}

export function productPage(count: number, totalElements: number, page = 0, size = 25): Page<ProductListItem> {
  return {
    items: Array.from({ length: count }, (_, index) => productRow(page * size + index + 1)),
    page,
    size,
    totalElements,
    totalPages: Math.ceil(totalElements / size),
  };
}

export const existingProduct: ProductDetails = {
  id: 15,
  name: 'Sherlock Holmes',
  ean: '9780140439076',
  categoryId: 7,
  categoryPath: 'Books / Fiction / Fantasy',
  status: 'ACTIVE',
  version: 4,
  createdAt: '2026-12-01T10:00:00Z',
  updatedAt: '2026-12-08T21:35:31.735123Z',
  completeness: { filled: 2, total: 2 },
  attributes: [
    { attributeId: 1, values: ['Arthur Conan Doyle'] },
    { attributeId: 3, values: [320] },
    { attributeId: 2, values: [101], dictionaryValues: [{ id: 101, value: 'Penguin' }] },
    { attributeId: 4, values: [false] },
  ],
};
