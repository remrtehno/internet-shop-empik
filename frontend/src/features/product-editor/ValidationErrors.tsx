import { Alert, AlertTitle, Box } from '@mui/material';

export interface ValidationMessage {
  label: string | null;
  message: string;
}

interface ValidationErrorsProps {
  title: string;
  messages: ValidationMessage[];
}

export function ValidationErrors({ title, messages }: ValidationErrorsProps) {
  return (
    <Alert severity="error" role="alert">
      <AlertTitle>{title}</AlertTitle>
      {messages.length > 0 ? (
        <Box component="ul" sx={{ m: 0, pl: 2.5 }}>
          {messages.map((m, index) => (
            <li key={index}>
              {m.label ? <strong>{m.label}: </strong> : null}
              {m.message}
            </li>
          ))}
        </Box>
      ) : null}
    </Alert>
  );
}
