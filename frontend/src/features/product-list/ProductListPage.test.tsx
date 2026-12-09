import { screen, waitFor, within } from '@testing-library/react';
import { installFetchMock, type FetchMock } from '../../test/fetchMock';
import { categories, dictionaryAttributes, productPage } from '../../test/fixtures';
import { renderApp } from '../../test/renderApp';

let api: FetchMock;

beforeEach(() => {
  api = installFetchMock();
  api.get('/api/categories', categories);
  api.get('/api/attributes', dictionaryAttributes);
  api.get('/api/products', ({ url }) => {
    const page = Number(url.searchParams.get('page') ?? 0);
    const size = Number(url.searchParams.get('size') ?? 25);
    return { body: productPage(Math.min(size, 120 - page * size), 120, page, size) };
  });
  api.get('/api/dictionaries/11/values', ({ url }) =>
    url.searchParams.get('ids') === '101'
      ? { body: { items: [{ id: 101, value: 'Penguin' }], page: 0, size: 20, hasNext: false } }
      : { body: { items: [], page: 0, size: 20, hasNext: false } },
  );
});

const lastProductQuery = () => api.requestsTo('GET', '/api/products').at(-1)?.url.searchParams;

describe('ProductListPage URL state', () => {
  it('restores filters, sorting and pagination from the URL', async () => {
    renderApp('/products?search=harry&categoryId=7&status=ACTIVE&attributeId=2&dictionaryValueId=101&sort=name,asc&page=2&size=10');

    await screen.findByText('Product 21');
    expect(Object.fromEntries(lastProductQuery() ?? [])).toEqual({
      search: 'harry',
      categoryId: '7',
      status: 'ACTIVE',
      attributeId: '2',
      dictionaryValueId: '101',
      sort: 'name,asc',
      page: '2',
      size: '10',
    });

    expect(screen.getByRole('textbox', { name: /search products/i })).toHaveValue('harry');
    expect(await screen.findByRole('combobox', { name: 'Category' })).toHaveValue('Books / Fiction / Fantasy');
    expect(screen.getByRole('combobox', { name: 'Status' })).toHaveTextContent('Active');
    expect(screen.getByRole('combobox', { name: 'Attribute' })).toHaveTextContent('Publisher');
    expect(await screen.findByRole('combobox', { name: 'Publisher value' })).toHaveValue('Penguin');
    expect(screen.getByRole('columnheader', { name: /name/i })).toHaveAttribute('aria-sort', 'ascending');
  });

  it('sanitizes unknown sort and invalid paging parameters', async () => {
    const { router } = renderApp('/products?sort=price,asc&page=-3&size=7&status=DELETED');

    await screen.findByText('Product 1');
    expect(Object.fromEntries(lastProductQuery() ?? [])).toEqual({ sort: 'updatedAt,desc', page: '0', size: '25' });
    await waitFor(() => expect(router.state.location.search).toBe('?sort=updatedAt,desc&page=0&size=25'));
  });

  it('debounces search input into the URL and resets to the first page', async () => {
    const { user, router } = renderApp('/products?page=3&size=10');
    await screen.findByText('Product 31');

    await user.type(screen.getByRole('textbox', { name: /search products/i }), 'dune');

    await waitFor(() => expect(lastProductQuery()?.get('search')).toBe('dune'));
    expect(lastProductQuery()?.get('page')).toBe('0');
    expect(router.state.location.search).toContain('search=dune');
    // One request for the initial page and one for the final debounced term, none per keystroke.
    expect(api.requestsTo('GET', '/api/products').filter((r) => r.url.searchParams.has('search'))).toHaveLength(1);
  });

  it('changes sort through the column headers', async () => {
    const { user } = renderApp('/products');
    await screen.findByText('Product 1');

    await user.click(within(screen.getByRole('columnheader', { name: /name/i })).getByRole('button'));
    await waitFor(() => expect(lastProductQuery()?.get('sort')).toBe('name,asc'));
  });

  it('shows an empty state with a way to clear filters', async () => {
    api.get('/api/products', { items: [], page: 0, size: 25, totalElements: 0, totalPages: 0 });
    const { user, router } = renderApp('/products?status=DRAFT');

    expect(await screen.findByText('No products match your filters')).toBeInTheDocument();
    await user.click(within(screen.getByRole('status')).getByRole('button', { name: 'Clear filters' }));
    await waitFor(() => expect(router.state.location.search).not.toContain('status'));
  });

  it('shows an error state with retry', async () => {
    let fail = true;
    api.get('/api/products', () =>
      fail ? { status: 500, body: { status: 500, code: 'INTERNAL_ERROR', detail: 'Unexpected server error' } } : { body: productPage(1, 1) },
    );
    const { user } = renderApp('/products');

    expect(await screen.findByText(/Unexpected server error/)).toBeInTheDocument();
    fail = false;
    await user.click(screen.getByRole('button', { name: 'Retry' }));
    expect(await screen.findByText('Product 1')).toBeInTheDocument();
  });
});

describe('ProductListPage selection', () => {
  it('selects the page, offers selecting all matching products, and clears on filter change', async () => {
    const { user } = renderApp('/products');
    await screen.findByText('Product 1');

    await user.click(screen.getByRole('checkbox', { name: 'Select product Product 2' }));
    expect(screen.getByText('1 product selected')).toBeInTheDocument();

    await user.click(screen.getByRole('checkbox', { name: 'Select all products on this page' }));
    expect(screen.getByText('25 products selected')).toBeInTheDocument();
    expect(screen.getByText(/All 25 on this page selected/)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Select all 120 matching products' }));
    expect(screen.getByText('All 120 matching products selected')).toBeInTheDocument();
    expect(screen.getByRole('checkbox', { name: 'Select product Product 3' })).toBeChecked();

    await user.click(screen.getByRole('combobox', { name: 'Status' }));
    await user.click(await screen.findByRole('option', { name: 'Active' }));

    expect(await screen.findByText('Selection cleared because the filters changed.')).toBeInTheDocument();
    expect(screen.getByText('No products selected')).toBeInTheDocument();
  });

  it('disables selection while the previous page is shown as a placeholder for the next one', async () => {
    let releaseNextPage = () => {};
    api.get('/api/products', ({ url }) => {
      const page = Number(url.searchParams.get('page') ?? 0);
      const body = productPage(25, 120, page, 25);
      if (page === 0) return { body };
      return new Promise((resolve) => {
        releaseNextPage = () => resolve({ body });
      });
    });
    const { user } = renderApp('/products');
    await screen.findByText('Product 1');

    await user.click(screen.getByRole('button', { name: /next page/i }));
    await waitFor(() => expect(screen.getByRole('checkbox', { name: 'Select product Product 1' })).toBeDisabled());
    expect(screen.getByRole('checkbox', { name: 'Select all products on this page' })).toBeDisabled();

    releaseNextPage();
    await screen.findByText('Product 26');
    expect(screen.getByRole('checkbox', { name: 'Select product Product 26' })).toBeEnabled();
  });

  it('keeps explicit selections across pages of the same filter', async () => {
    const { user } = renderApp('/products');
    await screen.findByText('Product 1');
    await user.click(screen.getByRole('checkbox', { name: 'Select product Product 1' }));

    await user.click(screen.getByRole('button', { name: /next page/i }));
    await screen.findByText('Product 26');
    await user.click(screen.getByRole('checkbox', { name: 'Select product Product 26' }));

    expect(screen.getByText('2 products selected')).toBeInTheDocument();
    expect(screen.queryByText(/Selection cleared/)).not.toBeInTheDocument();
  });
});
