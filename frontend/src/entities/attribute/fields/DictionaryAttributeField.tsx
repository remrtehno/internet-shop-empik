import { Box, Button } from '@mui/material';
import AddIcon from '@mui/icons-material/Add';
import { useState } from 'react';
import { CreateDictionaryValueDialog } from '../../dictionary/CreateDictionaryValueDialog';
import { DictionaryValueAutocomplete } from '../../dictionary/DictionaryValueAutocomplete';
import type { DictionaryValue } from '../../dictionary/types';
import { useNotify } from '../../../shared/components/SnackbarProvider';
import { asDictionaryValues } from '../formValue';
import { fieldId, type AttributeFieldProps } from './types';

export function DictionaryAttributeField({ definition, value, onChange, onBlur, required, error, helperText }: AttributeFieldProps) {
  const notify = useNotify();
  const [typed, setTyped] = useState('');
  const [creating, setCreating] = useState(false);
  const selected = asDictionaryValues(value);

  if (definition.dictionaryId === null) return null;

  const select = (created: DictionaryValue, alreadyExisted: boolean) => {
    setCreating(false);
    const next = definition.multiValued
      ? [...selected.filter((v) => v.id !== created.id), created]
      : [created];
    onChange(next);
    notify(
      alreadyExisted ? `“${created.value}” already existed and has been selected` : `“${created.value}” created and selected`,
      alreadyExisted ? 'info' : 'success',
    );
  };

  return (
    <Box sx={{ display: 'flex', gap: 1, alignItems: 'flex-start' }}>
      <DictionaryValueAutocomplete
        id={fieldId(definition)}
        dictionaryId={definition.dictionaryId}
        multiple={definition.multiValued}
        value={selected}
        onChange={onChange}
        onBlur={onBlur}
        label={definition.name}
        required={required}
        error={Boolean(error)}
        helperText={error ?? helperText}
        placeholder="Type to search"
        onInputTextChange={setTyped}
      />
      <Button
        onClick={() => setCreating(true)}
        startIcon={<AddIcon />}
        aria-label={`Create new ${definition.name} value`}
        sx={{ flexShrink: 0, height: 40 }}
      >
        New
      </Button>
      {creating ? (
        <CreateDictionaryValueDialog
          dictionaryId={definition.dictionaryId}
          attributeName={definition.name}
          initialValue={typed.trim()}
          onClose={() => setCreating(false)}
          onResolved={select}
        />
      ) : null}
    </Box>
  );
}
