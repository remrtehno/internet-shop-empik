import { Navigate, type RouteObject } from 'react-router-dom';
import { AppLayout } from './AppLayout';
import { NotFoundPage } from '../shared/components/NotFoundPage';
import { ProductListPage } from '../features/product-list/ProductListPage';

export const routes: RouteObject[] = [
  {
    element: <AppLayout />,
    children: [
      { index: true, element: <Navigate to="/products" replace /> },
      { path: 'products', element: <ProductListPage /> },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
];
