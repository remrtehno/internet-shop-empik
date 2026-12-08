import { Alert, Button, Dialog, DialogActions, DialogContent, DialogContentText, DialogTitle, TextField } from '@mui/material';
import { useId, useState, type FormEvent } from 'react';
import { isApiError } from '../../shared/api/ApiError';
import { useCreateDictionaryValue } from './api';
import type { DictionaryValue } from './types';

interface CreateDictionaryValueDialogProps {
  dictionaryId: number;
  attributeName: string;
  initialValue: string;
  onClose: () => void;
  /** Called with the created value, or with the existing one when the value already existed. */
  onResolved: (value: DictionaryValue, alreadyExisted: boolean) => void;
}

export function CreateDictionaryValueDialog({ dictionaryId, attributeName, initialValue, onClose, onResolved }: CreateDictionaryValueDialogProps) {
  const [text, setText] = useState(initialValue);
  const [fieldError, setFieldError] = useState<string | null>(null);
  const create = useCreateDictionaryValue(dictionaryId);
  const titleId = useId();

  const submit = (event: FormEvent) => {
    event.preventDefault();
    // The dialog is portalled, but React still bubbles submit to the surrounding editor form.
    event.stopPropagation();
    const value = text.trim();
    if (!value) {
      setFieldError('Enter a value');
      return;
    }
    create.mutate(value, {
      onSuccess: (created) => onResolved(created, false),
      onError: (error) => {
        if (isApiError(error, 'DICTIONARY_VALUE_ALREADY_EXISTS')) {
          // A concurrent insert can be reported without the existing value; then the user picks it from search.
          if (error.existingValue) onResolved(error.existingValue, true);
          else setFieldError('This value already exists. Close this dialog and search for it.');
        } else if (isApiError(error, 'VALIDATION_FAILED')) {
          setFieldError(error.errors[0]?.message ?? error.detail);
        }
      },
    });
  };

  const unexpectedError =
    create.error && !isApiError(create.error, 'VALIDATION_FAILED') && !isApiError(create.error, 'DICTIONARY_VALUE_ALREADY_EXISTS')
      ? create.error
      : null;

  return (
    <Dialog open onClose={onClose} aria-labelledby={titleId} maxWidth="xs" fullWidth>
      <form onSubmit={submit} noValidate>
        <DialogTitle id={titleId}>New {attributeName} value</DialogTitle>
        <DialogContent>
          <DialogContentText variant="body2" sx={{ mb: 2 }}>
            The value is added to the shared dictionary and selected for this product. Matching ignores case and surrounding spaces.
          </DialogContentText>
          {unexpectedError ? (
            <Alert severity="error" sx={{ mb: 2 }}>
              {unexpectedError.message}
            </Alert>
          ) : null}
          <TextField
            label="Value"
            value={text}
            onChange={(event) => {
              setText(event.target.value);
              setFieldError(null);
            }}
            error={fieldError !== null}
            helperText={fieldError ?? ' '}
            autoFocus
            fullWidth
            slotProps={{ htmlInput: { maxLength: 255 } }}
          />
        </DialogContent>
        <DialogActions>
          <Button onClick={onClose}>Cancel</Button>
          <Button type="submit" variant="contained" loading={create.isPending}>
            Create value
          </Button>
        </DialogActions>
      </form>
    </Dialog>
  );
}
