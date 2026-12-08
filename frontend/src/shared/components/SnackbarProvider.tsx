import { Alert, Snackbar, type AlertColor } from '@mui/material';
import { createContext, useCallback, useContext, useState, type ReactNode } from 'react';

type Notify = (message: string, severity?: AlertColor) => void;

const SnackbarContext = createContext<Notify | null>(null);

interface Message {
  key: number;
  text: string;
  severity: AlertColor;
}

export function SnackbarProvider({ children }: { children: ReactNode }) {
  const [message, setMessage] = useState<Message | null>(null);
  const notify = useCallback<Notify>((text, severity = 'success') => {
    setMessage({ key: Date.now(), text, severity });
  }, []);

  return (
    <SnackbarContext.Provider value={notify}>
      {children}
      <Snackbar
        key={message?.key}
        open={message !== null}
        autoHideDuration={5000}
        onClose={(_, reason) => reason !== 'clickaway' && setMessage(null)}
        anchorOrigin={{ vertical: 'bottom', horizontal: 'left' }}
      >
        {message ? (
          <Alert severity={message.severity} variant="filled" onClose={() => setMessage(null)} sx={{ minWidth: 280 }}>
            {message.text}
          </Alert>
        ) : undefined}
      </Snackbar>
    </SnackbarContext.Provider>
  );
}

export function useNotify(): Notify {
  const notify = useContext(SnackbarContext);
  if (!notify) throw new Error('useNotify must be used inside SnackbarProvider');
  return notify;
}
