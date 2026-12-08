import { Box, Button, FormControl, FormHelperText, FormLabel, IconButton, Stack, TextField } from '@mui/material';
import AddIcon from '@mui/icons-material/Add';
import CloseIcon from '@mui/icons-material/Close';
import { asStrings } from '../formValue';
import { fieldId, type AttributeFieldProps } from './types';

/** Several TEXT or NUMBER inputs for a multivalued attribute; blank rows are ignored on save. */
export function MultiValueField({ definition, value, onChange, onBlur, required, error, helperText }: AttributeFieldProps) {
  const values = asStrings(value);
  const rows = values.length > 0 ? values : [''];
  const labelId = `${fieldId(definition)}-label`;
  const numeric = definition.type === 'NUMBER';

  const update = (index: number, text: string) => {
    const next = [...rows];
    next[index] = text;
    onChange(next.length === 1 && next[0] === '' ? [] : next);
  };
  const remove = (index: number) => onChange(rows.filter((_, i) => i !== index));

  return (
    <FormControl component="fieldset" error={Boolean(error)} required={required} fullWidth onBlur={onBlur}>
      <FormLabel id={labelId} component="legend" sx={{ mb: 1, fontSize: '0.8rem' }}>
        {definition.name} (multiple values)
      </FormLabel>
      <Stack spacing={1}>
        {rows.map((text, index) => (
          <Box key={index} sx={{ display: 'flex', gap: 1, alignItems: 'center' }}>
            <TextField
              id={index === 0 ? fieldId(definition) : undefined}
              value={text}
              onChange={(event) => update(index, event.target.value)}
              error={Boolean(error)}
              fullWidth
              slotProps={{
                htmlInput: {
                  'aria-label': `${definition.name} value ${index + 1}`,
                  ...(numeric ? { inputMode: 'decimal' } : {}),
                },
              }}
            />
            {rows.length > 1 || text !== '' ? (
              <IconButton size="small" aria-label={`Remove ${definition.name} value ${index + 1}`} onClick={() => remove(index)}>
                <CloseIcon fontSize="small" />
              </IconButton>
            ) : null}
          </Box>
        ))}
      </Stack>
      <Box>
        <Button size="small" startIcon={<AddIcon />} onClick={() => onChange([...rows, ''])} sx={{ mt: 0.5 }}>
          Add {definition.name} value
        </Button>
      </Box>
      {error || helperText ? <FormHelperText>{error ?? helperText}</FormHelperText> : null}
    </FormControl>
  );
}
