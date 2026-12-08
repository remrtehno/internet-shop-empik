import { AppBar, Box, Container, Link, Toolbar, Typography } from '@mui/material';
import Inventory2Outlined from '@mui/icons-material/Inventory2Outlined';
import { Link as RouterLink, Outlet } from 'react-router-dom';

export function AppLayout() {
  return (
    <Box sx={{ minHeight: '100vh', bgcolor: 'background.default' }}>
      <AppBar position="sticky">
        <Toolbar variant="dense" sx={{ gap: 1.5 }}>
          <Inventory2Outlined color="primary" aria-hidden />
          <Link component={RouterLink} to="/products" underline="none" color="inherit">
            <Typography component="span" variant="h3">
              Product Catalog
            </Typography>
          </Link>
          <Typography variant="body2" color="text.secondary" sx={{ ml: 1 }}>
            Product information management
          </Typography>
        </Toolbar>
      </AppBar>
      <Container component="main" maxWidth="xl" sx={{ py: 3 }}>
        <Outlet />
      </Container>
    </Box>
  );
}
