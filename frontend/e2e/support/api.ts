import { expect, type APIRequestContext } from '@playwright/test';

export type AttributeType = 'TEXT' | 'NUMBER' | 'BOOLEAN' | 'DICTIONARY';
type Value = string | number | boolean;

export interface Category {
  id: number;
  name: string;
  path: string;
  depth: number;
}

export interface CategoryAttribute {
  id: number;
  code: string;
  name: string;
  type: AttributeType;
  multiValued: boolean;
  dictionaryId: number | null;
  required: boolean;
}

export interface Product {
  id: number;
  name: string;
  ean: string;
  status: 'DRAFT' | 'ACTIVE';
  version: number;
  attributes: { attributeId: number; values: Value[]; dictionaryValues?: { id: number; value: string }[] }[];
}

export interface CatalogFixture {
  category: Category;
  attributes: CategoryAttribute[];
  required: CategoryAttribute[];
  /** A required TEXT or NUMBER attribute: used to make a product incomplete through the UI. */
  requiredInput: CategoryAttribute;
  dictionary: CategoryAttribute;
  /** An optional, single-valued TEXT attribute whose name is unique across all attributes (for bulk updates). */
  bulkTarget: CategoryAttribute;
}

let counter = 0;

/** GS1 check digit, same rule the backend validates. */
function checkDigit(body: string): number {
  let sum = 0;
  for (let i = 0; i < body.length; i++) sum += Number(body[body.length - 1 - i]) * (i % 2 === 0 ? 3 : 1);
  return (10 - (sum % 10)) % 10;
}

/** Unique 13-digit EAN in the "2" prefix range (restricted circulation, never a real product). */
export function uniqueEan(): string {
  counter += 1;
  const seed = `${Date.now()}${String(counter).padStart(3, '0')}${Math.floor(Math.random() * 1000)}`;
  const body = `2${seed.slice(-11)}`;
  return `${body}${checkDigit(body)}`;
}

export function uniqueName(prefix: string): string {
  counter += 1;
  return `${prefix} ${Date.now().toString(36)}${counter}${Math.floor(Math.random() * 1e4).toString(36)}`;
}

async function getJson<T>(request: APIRequestContext, url: string): Promise<T> {
  const response = await request.get(url);
  expect(response.ok(), `GET ${url} -> ${response.status()}`).toBeTruthy();
  return (await response.json()) as T;
}

/**
 * The catalog is generated, so discover a category that suits the scenarios instead of hardcoding ids:
 * it needs a required TEXT/NUMBER attribute, a DICTIONARY attribute and an optional TEXT attribute.
 * Among suitable categories the one with the fewest required attributes keeps UI steps short.
 */
export async function discoverCatalog(request: APIRequestContext): Promise<CatalogFixture> {
  const categories = await getJson<Category[]>(request, '/api/categories');
  const allAttributes = await getJson<{ id: number; name: string }[]>(request, '/api/attributes');
  const nameCounts = new Map<string, number>();
  for (const a of allAttributes) nameCounts.set(a.name, (nameCounts.get(a.name) ?? 0) + 1);

  let best: CatalogFixture | null = null;
  for (const category of [...categories].sort((a, b) => b.depth - a.depth)) {
    const attributes = await getJson<CategoryAttribute[]>(request, `/api/categories/${category.id}/attributes`);
    const required = attributes.filter((a) => a.required);
    const requiredInput = required.find((a) => (a.type === 'TEXT' || a.type === 'NUMBER') && !a.multiValued);
    const dictionary = attributes.find((a) => a.type === 'DICTIONARY');
    const bulkTarget = attributes.find((a) => !a.required && a.type === 'TEXT' && !a.multiValued && nameCounts.get(a.name) === 1);
    if (!requiredInput || !dictionary || !bulkTarget) continue;
    if (!best || required.length < best.required.length) {
      best = { category, attributes, required, requiredInput, dictionary, bulkTarget };
      if (required.length <= 2) break;
    }
  }
  if (!best) throw new Error('No generated category has a required TEXT/NUMBER, a DICTIONARY and an optional unique TEXT attribute');
  return best;
}

export async function firstDictionaryValueId(request: APIRequestContext, dictionaryId: number): Promise<number> {
  const slice = await getJson<{ items: { id: number }[] }>(request, `/api/dictionaries/${dictionaryId}/values?page=0&size=1`);
  const first = slice.items[0];
  if (!first) throw new Error(`Dictionary ${dictionaryId} is empty`);
  return first.id;
}

/** Values that satisfy an attribute, used to build complete (ACTIVE-ready) products through the API. */
export async function sampleValue(request: APIRequestContext, attribute: CategoryAttribute): Promise<Value> {
  switch (attribute.type) {
    case 'TEXT':
      return 'E2E value';
    case 'NUMBER':
      return 42;
    case 'BOOLEAN':
      return true;
    case 'DICTIONARY':
      return firstDictionaryValueId(request, attribute.dictionaryId as number);
  }
}

export async function createProduct(
  request: APIRequestContext,
  fixture: CatalogFixture,
  options: { name: string; status: 'DRAFT' | 'ACTIVE'; complete: boolean },
): Promise<Product> {
  const attributes = options.complete
    ? await Promise.all(fixture.required.map(async (a) => ({ attributeId: a.id, values: [await sampleValue(request, a)] })))
    : [];
  const response = await request.post('/api/products', {
    data: { name: options.name, ean: uniqueEan(), categoryId: fixture.category.id, status: options.status, attributes },
  });
  expect(response.status(), await response.text()).toBe(201);
  return (await response.json()) as Product;
}

export async function getProduct(request: APIRequestContext, id: number): Promise<Product> {
  return getJson<Product>(request, `/api/products/${id}`);
}
