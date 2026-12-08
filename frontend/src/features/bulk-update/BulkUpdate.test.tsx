import { screen, waitFor, within } from '@testing-library/react';
import { installFetchMock, problem, type FetchMock } from '../../test/fetchMock';
import { allAttributes, categories, productPage } from '../../test/fixtures';
import { renderApp } from '../../test/renderApp';
import type { BulkJob, BulkJobRequest } from './api';

let api: FetchMock;

const job = (overrides: Partial<BulkJob> = {}): BulkJob => ({
  id: 9,
  status: 'RUNNING',
  attributeId: 4,
  selectionMode: 'IDS',
  totalCount: 120,
  processedCount: 40,
  updatedCount: 37,
  skippedCount: 2,
  failedCount: 0,
  conflictCount: 1,
  errorMessage: null,
  createdAt: '2026-12-08T21:00:00Z',
  startedAt: '2026-12-08T21:00:01Z',
  finishedAt: null,
  ...overrides,
});

beforeEach(() => {
  api = installFetchMock();
  api.get('/api/categories', categories);
  api.get('/api/attributes', ({ url }) => ({
    body: url.searchParams.get('type') ? allAttributes.filter((a) => a.type === url.searchParams.get('type')) : allAttributes,
  }));
  api.get('/api/products', ({ url }) => ({ body: productPage(25, 120, Number(url.searchParams.get('page') ?? 0)) }));
  api.post('/api/bulk-jobs', () => ({ status: 202, body: job({ status: 'PENDING', processedCount: 0, updatedCount: 0, skippedCount: 0, conflictCount: 0 }) }));
  api.get('/api/bulk-jobs/9', job({ status: 'COMPLETED', processedCount: 120, updatedCount: 117 }));
  api.get('/api/bulk-jobs/9/items', { items: [], page: 0, size: 25, totalElements: 0, totalPages: 0 });
});

const bulkRequest = () => api.requestsTo('POST', '/api/bulk-jobs')[0]?.body as BulkJobRequest | undefined;

async function chooseAttribute(user: ReturnType<typeof renderApp>['user'], name: string) {
  const dialog = await screen.findByRole('dialog', { name: 'Bulk update' });
  await user.click(within(dialog).getByRole('combobox', { name: 'Attribute' }));
  await user.click(await screen.findByRole('option', { name: new RegExp(`^${name}`) }));
  return dialog;
}

describe('Bulk update', () => {
  it('updates explicitly selected products and opens the job page', async () => {
    const { user, router } = renderApp('/products');
    await screen.findByText('Product 1');
    await user.click(screen.getByRole('checkbox', { name: 'Select product Product 1' }));
    await user.click(screen.getByRole('checkbox', { name: 'Select product Product 2' }));
    await user.click(screen.getByRole('button', { name: 'Bulk update' }));

    const dialog = await chooseAttribute(user, 'Hardcover');
    expect(dialog).toHaveTextContent('Target: 2 selected products');
    await user.click(within(dialog).getByRole('button', { name: 'Yes' }));
    await user.click(within(dialog).getByRole('button', { name: 'Update 2 products' }));

    await waitFor(() => expect(router.state.location.pathname).toBe('/bulk-jobs/9'));
    expect(bulkRequest()).toEqual({ selection: { mode: 'IDS', productIds: [1, 2] }, attributeId: 4, values: [true] });
  });

  it('targets the filter snapshot when all matching products are selected and supports clearing values', async () => {
    const { user } = renderApp('/products?status=ACTIVE&search=dune');
    await screen.findByText('Product 1');
    await user.click(screen.getByRole('checkbox', { name: 'Select all products on this page' }));
    await user.click(screen.getByRole('button', { name: 'Select all 120 matching products' }));
    await user.click(screen.getByRole('button', { name: 'Bulk update' }));

    const dialog = await chooseAttribute(user, 'Author');
    expect(dialog).toHaveTextContent('Target: All 120 products matching current filters');
    expect(dialog).toHaveTextContent('Search “dune” · Status Active');
    expect(dialog).toHaveTextContent('replace the whole existing list');

    await user.click(within(dialog).getByRole('checkbox', { name: /Clear values/ }));
    await user.click(within(dialog).getByRole('button', { name: 'Clear values on 120 products' }));

    await waitFor(() =>
      expect(bulkRequest()).toEqual({
        selection: { mode: 'FILTER', filters: { search: 'dune', status: 'ACTIVE' } },
        attributeId: 1,
        values: [],
      }),
    );
  });

  it('requires a value unless clearing, and shows server rejections', async () => {
    api.post('/api/bulk-jobs', problem(422, 'VALIDATION_FAILED', 'Bulk request is invalid', {
      errors: [{ field: 'selection', attributeId: null, code: 'REQUIRED', message: 'No products match the selection' }],
    }));
    const { user } = renderApp('/products');
    await screen.findByText('Product 1');
    await user.click(screen.getByRole('checkbox', { name: 'Select product Product 1' }));
    await user.click(screen.getByRole('button', { name: 'Bulk update' }));

    const dialog = await chooseAttribute(user, 'Hardcover');
    await user.click(within(dialog).getByRole('button', { name: 'Update 1 product' }));
    expect(dialog).toHaveTextContent('Enter a value, or choose “Clear values”');
    expect(api.requestsTo('POST', '/api/bulk-jobs')).toHaveLength(0);

    await user.click(within(dialog).getByRole('button', { name: 'No' }));
    await user.click(within(dialog).getByRole('button', { name: 'Update 1 product' }));
    expect(await within(dialog).findByText('No products match the selection')).toBeInTheDocument();
  });

  it('polls job progress until it completes and lists problem items', async () => {
    let polls = 0;
    api.get('/api/bulk-jobs/9', () => {
      polls += 1;
      return { body: polls < 2 ? job() : job({ status: 'COMPLETED', processedCount: 120, updatedCount: 116, skippedCount: 3, conflictCount: 1, finishedAt: '2026-12-08T21:01:00Z' }) };
    });
    api.get('/api/bulk-jobs/9/items', ({ url }) => {
      expect(url.searchParams.get('outcome')).toBe('PROBLEMS');
      return {
        body: {
          items: [
            { productId: 1002, productName: 'Puzzle box', ean: '4006381333931', status: 'SKIPPED', errorCode: 'ATTRIBUTE_NOT_APPLICABLE', message: "Attribute 'Hardcover' does not apply to category 'Toys'" },
            { productId: 1003, productName: 'Atlas', ean: '9780140439076', status: 'CONFLICT', errorCode: 'VERSION_CONFLICT', message: 'Product changed after the job was created' },
          ],
          page: 0,
          size: 25,
          totalElements: 2,
          totalPages: 1,
        },
      };
    });

    renderApp('/bulk-jobs/9');

    expect(await screen.findByText('Processed 40 of 120 products')).toBeInTheDocument();
    expect(screen.getByText('Running')).toBeInTheDocument();

    expect(await screen.findByText('Processed 120 of 120 products', undefined, { timeout: 3000 })).toBeInTheDocument();
    expect(screen.getByText('Completed')).toBeInTheDocument();
    const counters = screen.getByText('Updated').parentElement as HTMLElement;
    expect(counters).toHaveTextContent('116');

    const table = await screen.findByRole('table', { name: 'Products that were not updated' });
    expect(within(table).getByRole('link', { name: 'Puzzle box' })).toHaveAttribute('href', '/products/1002');
    expect(within(table).getByText('ATTRIBUTE_NOT_APPLICABLE')).toBeInTheDocument();
    expect(within(table).getByText('VERSION_CONFLICT')).toBeInTheDocument();

    const pollsAtCompletion = polls;
    await new Promise((resolve) => setTimeout(resolve, 1500));
    expect(polls).toBe(pollsAtCompletion);
  });
});
