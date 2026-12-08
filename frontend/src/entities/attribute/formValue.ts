import type { DictionaryValue } from '../dictionary/types';
import type { AttributeDefinition, AttributeValue } from './types';

/**
 * Form-side representation of one attribute's values. The element type follows the attribute type:
 * TEXT and NUMBER keep raw input strings, BOOLEAN keeps booleans, DICTIONARY keeps {id, value}
 * so labels can be shown without searching. Single-valued attributes hold at most one element;
 * an empty array means "not set".
 */
export type AttributeFormValue = string[] | boolean[] | DictionaryValue[];

export function asStrings(value: AttributeFormValue | undefined): string[] {
  return (value ?? []).filter((v): v is string => typeof v === 'string');
}

export function asBooleans(value: AttributeFormValue | undefined): boolean[] {
  return (value ?? []).filter((v): v is boolean => typeof v === 'boolean');
}

export function asDictionaryValues(value: AttributeFormValue | undefined): DictionaryValue[] {
  return (value ?? []).filter((v): v is DictionaryValue => typeof v === 'object' && v !== null);
}

export function parseNumber(raw: string): number | null {
  const trimmed = raw.trim();
  if (!/^[-+]?(\d+\.?\d*|\.\d+)([eE][-+]?\d+)?$/.test(trimmed)) return null;
  const value = Number(trimmed);
  return Number.isFinite(value) ? value : null;
}

/** Typed API values for one attribute; blank inputs are dropped (= not populated). */
export function toApiValues(definition: AttributeDefinition, value: AttributeFormValue | undefined): AttributeValue[] {
  switch (definition.type) {
    case 'TEXT':
      return asStrings(value)
        .map((v) => v.trim())
        .filter((v) => v !== '');
    case 'NUMBER':
      return asStrings(value)
        .map(parseNumber)
        .filter((v): v is number => v !== null);
    case 'BOOLEAN':
      return asBooleans(value);
    case 'DICTIONARY':
      return asDictionaryValues(value).map((v) => v.id);
  }
}

export function isPopulated(definition: AttributeDefinition, value: AttributeFormValue | undefined): boolean {
  return toApiValues(definition, value).length > 0;
}

/** Client-side rule: NUMBER entries must parse. Everything else is left to the backend. */
export function validateAttributeValue(definition: AttributeDefinition, value: AttributeFormValue | undefined): string | true {
  if (definition.type !== 'NUMBER') return true;
  const invalid = asStrings(value).some((v) => v.trim() !== '' && parseNumber(v) === null);
  return invalid ? 'Enter a valid number' : true;
}
