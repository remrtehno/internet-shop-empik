import { Button, Paper, Stack, Typography } from '@mui/material';
import { Link as RouterLink } from 'react-router-dom';

export function NotFoundPage({ message = 'The page you are looking for does not exist.' }: { message?: string }) {
  return (
    <Paper sx={{ p: 4 }}>
      <Stack spacing={2} alignItems="flex-start">
        <Typography variant="h1">Not found</Typography>
        <Typography color="text.secondary">{message}</Typography>
        <Button component={RouterLink} to="/products" variant="contained">
          Back to products
        </Button>
      </Stack>
    </Paper>
  );
}
