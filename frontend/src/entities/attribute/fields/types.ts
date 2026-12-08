import type { AttributeFormValue } from '../formValue';
import type { AttributeDefinition } from '../types';

export interface AttributeFieldProps {
  definition: AttributeDefinition;
  value: AttributeFormValue;
  onChange: (value: AttributeFormValue) => void;
  onBlur?: () => void;
  /** Shows the required marker; the requirement itself is enforced by the backend for ACTIVE products. */
  required?: boolean;
  error?: string;
  helperText?: string;
}

export const fieldId = (definition: AttributeDefinition) => `attribute-${definition.id}`;
