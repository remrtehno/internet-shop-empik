import { isPopulated, toApiValues, type AttributeFormValue } from '../../entities/attribute/formValue';
import type { CategoryAttribute } from '../../entities/attribute/types';
import type { ProductDetails, ProductStatus, ProductWriteRequest } from '../../entities/product/types';

export interface ProductFormValues {
  name: string;
  ean: string;
  categoryId: number | null;
  status: ProductStatus;
  /** Keyed by attributeKey(id): numeric keys would be treated as array indices by React Hook Form. */
  attributes: Record<string, AttributeFormValue>;
}

export const attributeKey = (attributeId: number) => `a${attributeId}`;
export const attributeFieldName = (attributeId: number) => `attributes.${attributeKey(attributeId)}` as const;

export const emptyFormValues: ProductFormValues = { name: '', ean: '', categoryId: null, status: 'DRAFT', attributes: {} };

export function toFormValues(product: ProductDetails): ProductFormValues {
  const attributes: Record<string, AttributeFormValue> = {};
  for (const { attributeId, values, dictionaryValues } of product.attributes) {
    if (dictionaryValues) {
      const labels = new Map(dictionaryValues.map((v) => [v.id, v.value]));
      attributes[attributeKey(attributeId)] = values
        .filter((v): v is number => typeof v === 'number')
        .map((id) => ({ id, value: labels.get(id) ?? `#${id}` }));
    } else if (values.every((v) => typeof v === 'boolean')) {
      attributes[attributeKey(attributeId)] = values.filter((v): v is boolean => typeof v === 'boolean');
    } else {
      attributes[attributeKey(attributeId)] = values.map(String);
    }
  }
  return { name: product.name, ean: product.ean, categoryId: product.categoryId, status: product.status, attributes };
}

/** Full desired state: every attribute applicable to the category, with typed (possibly empty) values. */
export function toWriteRequest(values: ProductFormValues, definitions: CategoryAttribute[], version: number | undefined): ProductWriteRequest {
  if (values.categoryId === null) throw new Error('Category is required');
  return {
    name: values.name.trim(),
    ean: values.ean.trim(),
    categoryId: values.categoryId,
    status: values.status,
    ...(version !== undefined ? { version } : {}),
    attributes: definitions.map((definition) => ({
      attributeId: definition.id,
      values: toApiValues(definition, values.attributes[attributeKey(definition.id)]),
    })),
  };
}

export function missingRequired(definitions: CategoryAttribute[], attributes: ProductFormValues['attributes']): CategoryAttribute[] {
  return definitions.filter((d) => d.required && !isPopulated(d, attributes[attributeKey(d.id)]));
}

/** Attributes that currently hold values but do not exist in the target category. */
export function discardedOnCategoryChange(
  current: CategoryAttribute[],
  next: CategoryAttribute[],
  attributes: ProductFormValues['attributes'],
): CategoryAttribute[] {
  const nextIds = new Set(next.map((d) => d.id));
  return current.filter((d) => !nextIds.has(d.id) && isPopulated(d, attributes[attributeKey(d.id)]));
}
