import { Box, CircularProgress } from '@mui/material';
import { useParams } from 'react-router-dom';
import { useProduct } from '../../entities/product/api';
import { isApiError } from '../../shared/api/ApiError';
import { ErrorState } from '../../shared/components/ErrorState';
import { NotFoundPage } from '../../shared/components/NotFoundPage';
import { ProductForm } from './ProductForm';

export function ProductEditorPage() {
  const { id } = useParams();
  if (id === undefined) return <ProductEditor key="new" productId={null} />;
  if (!/^\d{1,15}$/.test(id) || Number(id) === 0) return <NotFoundPage message="This product does not exist." />;
  // Keyed so that moving from /products/new to /products/:id after creation starts a fresh editor.
  return <ProductEditor key={id} productId={Number(id)} />;
}

function ProductEditor({ productId }: { productId: number | null }) {
  const product = useProduct(productId);

  if (productId === null) return <ProductForm product={null} onReload={() => Promise.resolve(undefined)} />;
  if (product.isPending) {
    return (
      <Box sx={{ display: 'flex', justifyContent: 'center', py: 8 }}>
        <CircularProgress aria-label="Loading product" />
      </Box>
    );
  }
  if (product.isError) {
    return isApiError(product.error, 'PRODUCT_NOT_FOUND') || (isApiError(product.error) && product.error.status === 404) ? (
      <NotFoundPage message="This product does not exist or was removed." />
    ) : (
      <ErrorState error={product.error} title="Product could not be loaded" onRetry={() => void product.refetch()} />
    );
  }
  return <ProductForm product={product.data} onReload={async () => (await product.refetch()).data} />;
}
