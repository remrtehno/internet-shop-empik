import { Button, Dialog, DialogActions, DialogContent, DialogContentText, DialogTitle } from '@mui/material';
import { useId } from 'react';

interface ConflictDialogProps {
  open: boolean;
  loadedVersion: number | undefined;
  currentVersion: number | undefined;
  reloading: boolean;
  onReload: () => void;
  onKeepEditing: () => void;
}

export function ConflictDialog({ open, loadedVersion, currentVersion, reloading, onReload, onKeepEditing }: ConflictDialogProps) {
  const titleId = useId();
  const descriptionId = useId();
  return (
    <Dialog open={open} onClose={onKeepEditing} aria-labelledby={titleId} aria-describedby={descriptionId} maxWidth="sm">
      <DialogTitle id={titleId}>This product was changed by someone else</DialogTitle>
      <DialogContent>
        <DialogContentText id={descriptionId}>
          Your changes were not saved because another user or a bulk update modified the product after you opened it
          {loadedVersion !== undefined && currentVersion !== undefined
            ? ` (you edited version ${loadedVersion}, the latest is version ${currentVersion})`
            : ''}
          .
        </DialogContentText>
        <DialogContentText sx={{ mt: 1.5 }}>
          Reload the latest version to continue from the current data — your unsaved edits will be replaced. Keep editing
          if you want to copy your changes first; saving again will conflict until you reload.
        </DialogContentText>
      </DialogContent>
      <DialogActions>
        <Button onClick={onKeepEditing}>Keep editing</Button>
        <Button onClick={onReload} variant="contained" loading={reloading}>
          Reload latest
        </Button>
      </DialogActions>
    </Dialog>
  );
}
