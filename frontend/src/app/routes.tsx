import { Navigate, type RouteObject } from 'react-router-dom';
import { AppLayout } from './AppLayout';
import { NotFoundPage } from '../shared/components/NotFoundPage';
import { ProductListPage } from '../features/product-list/ProductListPage';
import { ProductEditorPage } from '../features/product-editor/ProductEditorPage';
import { BulkJobPage } from '../features/bulk-update/BulkJobPage';

export const routes: RouteObject[] = [
  {
    element: <AppLayout />,
    children: [
      { index: true, element: <Navigate to="/products" replace /> },
      { path: 'products', element: <ProductListPage /> },
      { path: 'products/new', element: <ProductEditorPage /> },
      { path: 'products/:id', element: <ProductEditorPage /> },
      { path: 'bulk-jobs/:id', element: <BulkJobPage /> },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
];
