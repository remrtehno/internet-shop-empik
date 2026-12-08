import { FormControl, FormHelperText, FormLabel, ToggleButton, ToggleButtonGroup } from '@mui/material';
import { asBooleans } from '../formValue';
import { fieldId, type AttributeFieldProps } from './types';

type Choice = 'true' | 'false' | 'unset';

/** Three explicit states: "No" (false) is a real, populated value, distinct from "Not set". */
export function BooleanAttributeField({ definition, value, onChange, onBlur, required, error, helperText }: AttributeFieldProps) {
  const current = asBooleans(value)[0];
  const choice: Choice = current === undefined ? 'unset' : current ? 'true' : 'false';
  const labelId = `${fieldId(definition)}-label`;
  const helperId = `${fieldId(definition)}-helper`;
  const help = error ?? helperText;

  return (
    <FormControl error={Boolean(error)} required={required} onBlur={onBlur}>
      <FormLabel id={labelId} sx={{ mb: 0.5, fontSize: '0.8rem' }}>
        {definition.name}
      </FormLabel>
      <ToggleButtonGroup
        exclusive
        size="small"
        value={choice}
        aria-labelledby={labelId}
        aria-describedby={help ? helperId : undefined}
        onChange={(_, next: Choice | null) => {
          // Clicking the active button would deselect it; "Not set" is its own explicit option instead.
          if (next === null) return;
          onChange(next === 'unset' ? [] : [next === 'true']);
        }}
      >
        <ToggleButton value="true">Yes</ToggleButton>
        <ToggleButton value="false">No</ToggleButton>
        <ToggleButton value="unset">Not set</ToggleButton>
      </ToggleButtonGroup>
      {help ? <FormHelperText id={helperId}>{help}</FormHelperText> : null}
    </FormControl>
  );
}
