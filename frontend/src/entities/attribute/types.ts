export type AttributeType = 'TEXT' | 'NUMBER' | 'BOOLEAN' | 'DICTIONARY';

export interface AttributeDefinition {
  id: number;
  code: string;
  name: string;
  type: AttributeType;
  multiValued: boolean;
  dictionaryId: number | null;
  dictionaryName?: string | null;
}

/** Attribute definition as it applies to one category (GET /api/categories/{id}/attributes). */
export interface CategoryAttribute extends AttributeDefinition {
  required: boolean;
  inherited: boolean;
}

/** Typed attribute value as exchanged with the API: dictionary values are referenced by id. */
export type AttributeValue = string | number | boolean;
