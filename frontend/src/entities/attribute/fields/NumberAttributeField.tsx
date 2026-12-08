import { TextField } from '@mui/material';
import { asStrings } from '../formValue';
import { fieldId, type AttributeFieldProps } from './types';

/** Text input with a decimal keyboard: keeps the raw text so partial input like "-" or "1." is not lost. */
export function NumberAttributeField({ definition, value, onChange, onBlur, required, error, helperText }: AttributeFieldProps) {
  return (
    <TextField
      id={fieldId(definition)}
      label={definition.name}
      value={asStrings(value)[0] ?? ''}
      onChange={(event) => onChange(event.target.value === '' ? [] : [event.target.value])}
      onBlur={onBlur}
      required={required}
      error={Boolean(error)}
      helperText={error ?? helperText}
      fullWidth
      slotProps={{ htmlInput: { inputMode: 'decimal' } }}
    />
  );
}
