import { screen, waitFor, within } from '@testing-library/react';
import type { ProductDetails, ProductWriteRequest } from '../../entities/product/types';
import { installFetchMock, problem, type FetchMock } from '../../test/fetchMock';
import { bookAttributes, categories, existingProduct, toyAttributes } from '../../test/fixtures';
import { renderApp } from '../../test/renderApp';

let api: FetchMock;

beforeEach(() => {
  api = installFetchMock();
  api.get('/api/categories', categories);
  api.get('/api/categories/7/attributes', bookAttributes);
  api.get('/api/categories/20/attributes', toyAttributes);
  api.get('/api/products/15', existingProduct);
  api.get('/api/dictionaries/11/values', ({ url }) => {
    const query = url.searchParams.get('query') ?? '';
    const all = [
      { id: 101, value: 'Penguin' },
      { id: 102, value: 'Penguin Classics' },
      { id: 103, value: 'Pan Macmillan' },
    ];
    return { body: { items: all.filter((v) => v.value.toLowerCase().includes(query.toLowerCase())), page: 0, size: 20, hasNext: false } };
  });
  api.put('/api/products/15', ({ body }) => ({ body: saved(body as ProductWriteRequest) }));
});

function saved(body: ProductWriteRequest): ProductDetails {
  return { ...existingProduct, name: body.name, status: body.status, version: (body.version ?? 0) + 1 };
}

const lastPutBody = () => api.requestsTo('PUT', '/api/products/15').at(-1)?.body as ProductWriteRequest | undefined;
const valuesOf = (body: ProductWriteRequest | undefined, attributeId: number) =>
  body?.attributes.find((a) => a.attributeId === attributeId)?.values;

async function openExisting() {
  const view = renderApp('/products/15');
  await screen.findByRole('heading', { name: 'Sherlock Holmes' });
  await screen.findByRole('region', { name: 'Required attributes' });
  return view;
}

describe('ProductEditorPage', () => {
  it('renders attribute fields from the category definition with required and optional groups', async () => {
    await openExisting();

    const required = screen.getByRole('region', { name: 'Required attributes' });
    const optional = screen.getByRole('region', { name: 'Optional attributes' });

    expect(within(required).getByRole('group', { name: /Author \(multiple values\)/ })).toBeInTheDocument();
    expect(within(required).getByRole('textbox', { name: 'Author value 1' })).toHaveValue('Arthur Conan Doyle');
    expect(within(required).getByRole('textbox', { name: /Pages/ })).toHaveValue('320');
    expect(within(required).getByRole('textbox', { name: /Pages/ })).toBeRequired();
    expect(within(required).getAllByText(/Required for ACTIVE/)).toHaveLength(2);

    expect(within(optional).getByRole('combobox', { name: 'Publisher' })).toHaveValue('Penguin');
    expect(within(optional).getByRole('group', { name: 'Hardcover' })).toBeInTheDocument();
    expect(within(optional).getByRole('textbox', { name: 'Subtitle' })).not.toBeRequired();
    expect(within(optional).queryByText(/Required for ACTIVE/)).not.toBeInTheDocument();
  });

  it('shows the current server state when a cached product is opened again', async () => {
    const { router } = await openExisting();
    await router.navigate('/products');
    await screen.findByRole('heading', { name: 'Products' });

    // Changed in the meantime by a bulk job or another user, without this client's cache knowing.
    api.get('/api/products/15', { ...existingProduct, name: 'Sherlock Holmes (bulk updated)', version: existingProduct.version + 1 });
    await router.navigate('/products/15');

    expect(await screen.findByRole('heading', { name: 'Sherlock Holmes (bulk updated)' })).toBeInTheDocument();
    expect(api.requestsTo('GET', '/api/products/15')).toHaveLength(2);
  });

  it('treats boolean false, true and unset as distinct values', async () => {
    const { user } = await openExisting();
    const hardcover = screen.getByRole('group', { name: 'Hardcover' });

    expect(within(hardcover).getByRole('button', { name: 'No' })).toHaveAttribute('aria-pressed', 'true');

    await user.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(valuesOf(lastPutBody(), 4)).toEqual([false]));

    await user.click(within(hardcover).getByRole('button', { name: 'Not set' }));
    await user.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(valuesOf(lastPutBody(), 4)).toEqual([]));

    await user.click(within(hardcover).getByRole('button', { name: 'Yes' }));
    await user.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(valuesOf(lastPutBody(), 4)).toEqual([true]));
  });

  it('searches the dictionary on the server with a debounced query', async () => {
    const { user } = await openExisting();
    const publisher = screen.getByRole('combobox', { name: 'Publisher' });

    await user.clear(publisher);
    await user.type(publisher, 'classics');

    const queries = () =>
      api
        .requestsTo('GET', '/api/dictionaries/11/values')
        .map((r) => r.url.searchParams.get('query'))
        .filter((q) => q);
    await waitFor(() => expect(queries()).toContain('classics'));
    expect(await screen.findByRole('option', { name: 'Penguin Classics' })).toBeInTheDocument();
    await waitFor(() => expect(screen.queryByRole('option', { name: 'Pan Macmillan' })).not.toBeInTheDocument());
    // One request for the settled input, none for the intermediate keystrokes.
    expect(queries()).toEqual(['classics']);
    expect(api.requestsTo('GET', '/api/dictionaries/11/values').at(-1)?.url.searchParams.get('size')).toBe('20');

    await user.click(screen.getByRole('option', { name: 'Penguin Classics' }));
    await user.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(valuesOf(lastPutBody(), 2)).toEqual([102]));
  });

  it('maps 422 validation errors onto fields and lists them in a summary', async () => {
    api.put(
      '/api/products/15',
      problem(422, 'VALIDATION_FAILED', 'Product cannot be ACTIVE: 1 required attribute is missing', {
        errors: [{ field: 'attributes[1]', attributeId: 3, code: 'REQUIRED_ATTRIBUTE_MISSING', message: "Attribute 'Pages' is required for ACTIVE products" }],
      }),
    );
    const { user } = await openExisting();

    await user.clear(screen.getByRole('textbox', { name: /Pages/ }));
    await user.click(screen.getByRole('button', { name: 'Save' }));

    const summary = await screen.findByRole('alert');
    expect(summary).toHaveTextContent('Product cannot be ACTIVE: 1 required attribute is missing');
    expect(summary).toHaveTextContent("Pages: Attribute 'Pages' is required for ACTIVE products");
    expect(screen.getByRole('textbox', { name: /Pages/ })).toHaveAccessibleDescription("Attribute 'Pages' is required for ACTIVE products");
    expect(valuesOf(lastPutBody(), 3)).toEqual([]);
  });

  it('shows a conflict dialog on 409 and reloads the latest version', async () => {
    api.put('/api/products/15', problem(409, 'VERSION_CONFLICT', 'Product was modified concurrently', { currentVersion: 5 }));
    const { user } = await openExisting();

    const name = screen.getByRole('textbox', { name: 'Name' });
    await user.clear(name);
    await user.type(name, 'My local edit');
    await user.click(screen.getByRole('button', { name: 'Save' }));

    const dialog = await screen.findByRole('dialog', { name: 'This product was changed by someone else' });
    expect(dialog).toHaveTextContent('you edited version 4, the latest is version 5');

    api.get('/api/products/15', { ...existingProduct, name: 'Sherlock Holmes (2nd edition)', version: 5 });
    api.put('/api/products/15', ({ body }) => ({ body: saved(body as ProductWriteRequest) }));
    await user.click(within(dialog).getByRole('button', { name: 'Reload latest' }));

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    expect(screen.getByRole('textbox', { name: 'Name' })).toHaveValue('Sherlock Holmes (2nd edition)');

    await user.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(lastPutBody()?.version).toBe(5));
  });

  it('confirms before discarding values on category change and keeps shared attributes', async () => {
    const { user } = await openExisting();
    const category = screen.getByRole('combobox', { name: 'Category' });

    await user.click(category);
    await user.click(await screen.findByRole('option', { name: 'Toys' }));

    const dialog = await screen.findByRole('dialog', { name: 'Change category?' });
    expect(dialog).toHaveTextContent('These values will be discarded');
    for (const name of ['Author', 'Pages', 'Publisher']) expect(within(dialog).getByText(name)).toBeInTheDocument();
    expect(within(dialog).queryByText('Hardcover')).not.toBeInTheDocument();

    await user.click(within(dialog).getByRole('button', { name: 'Cancel' }));
    expect(category).toHaveValue('Books / Fiction / Fantasy');

    await user.click(category);
    await user.click(await screen.findByRole('option', { name: 'Toys' }));
    await user.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Change category' }));

    expect(await screen.findByRole('textbox', { name: /Minimum age/ })).toBeInTheDocument();
    expect(screen.queryByRole('group', { name: /Author/ })).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(lastPutBody()?.categoryId).toBe(20));
    expect(lastPutBody()?.attributes).toEqual([
      { attributeId: 4, values: [false] },
      { attributeId: 9, values: [] },
    ]);
  });

  it('selects the existing value when creating a duplicate dictionary value', async () => {
    api.post(
      '/api/dictionaries/11/values',
      problem(409, 'DICTIONARY_VALUE_ALREADY_EXISTS', 'Value already exists', { existingValue: { id: 103, value: 'Pan Macmillan' } }),
    );
    const { user } = await openExisting();

    await user.click(screen.getByRole('button', { name: 'Create new Publisher value' }));
    const dialog = await screen.findByRole('dialog', { name: 'New Publisher value' });
    await user.type(within(dialog).getByRole('textbox', { name: 'Value' }), ' pan macmillan ');
    await user.click(within(dialog).getByRole('button', { name: 'Create value' }));

    expect(await screen.findByText('“Pan Macmillan” already existed and has been selected')).toBeInTheDocument();
    expect(screen.getByRole('combobox', { name: 'Publisher' })).toHaveValue('Pan Macmillan');
    expect(api.requestsTo('POST', '/api/dictionaries/11/values')[0]?.body).toEqual({ value: 'pan macmillan' });
    // The dialog's submit must not also submit the product form.
    expect(api.requestsTo('PUT', '/api/products/15')).toHaveLength(0);
  });

  it('creates an incomplete DRAFT product without blocking on required attributes', async () => {
    api.post('/api/products', ({ body }) => ({
      status: 201,
      body: { ...existingProduct, ...(body as ProductWriteRequest), id: 99, version: 0, attributes: [], completeness: { filled: 0, total: 2 } },
    }));
    api.get('/api/products/99', { ...existingProduct, id: 99, name: 'Draft book', status: 'DRAFT', version: 0, attributes: [] });
    const { user, router } = renderApp('/products/new');

    await user.type(await screen.findByRole('textbox', { name: 'Name' }), 'Draft book');
    await user.type(screen.getByRole('textbox', { name: 'EAN' }), '0012345678905');
    await user.click(screen.getByRole('combobox', { name: 'Category' }));
    await user.click(await screen.findByRole('option', { name: 'Books / Fiction / Fantasy' }));
    await screen.findByRole('region', { name: 'Required attributes' });

    await user.click(screen.getByRole('button', { name: 'Create product' }));

    await waitFor(() => expect(router.state.location.pathname).toBe('/products/99'));
    const body = api.requestsTo('POST', '/api/products')[0]?.body as ProductWriteRequest;
    expect(body).toMatchObject({ name: 'Draft book', ean: '0012345678905', categoryId: 7, status: 'DRAFT' });
    expect(body.version).toBeUndefined();
    expect(valuesOf(body, 1)).toEqual([]);
  });

  it('blocks invalid EANs on the client', async () => {
    const { user } = renderApp('/products/new');
    await user.type(await screen.findByRole('textbox', { name: 'Name' }), 'Book');
    await user.type(screen.getByRole('textbox', { name: 'EAN' }), '1234567');
    await user.click(screen.getByRole('button', { name: 'Create product' }));

    expect(await screen.findByText('EAN must be 8, 12, 13 or 14 digits with a valid check digit')).toBeInTheDocument();
    expect(screen.getByText('Category is required')).toBeInTheDocument();
    expect(api.requestsTo('POST', '/api/products')).toHaveLength(0);
  });

  it('warns before leaving with unsaved changes', async () => {
    const { user, router } = await openExisting();
    await user.type(screen.getByRole('textbox', { name: 'Subtitle' }), 'A study in scarlet');
    await user.click(screen.getByRole('link', { name: 'Back to list' }));

    const dialog = await screen.findByRole('dialog', { name: 'Discard unsaved changes?' });
    await user.click(within(dialog).getByRole('button', { name: 'Stay on page' }));
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    expect(router.state.location.pathname).toBe('/products/15');

    await user.click(screen.getByRole('link', { name: 'Back to list' }));
    await user.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Discard changes' }));
    await waitFor(() => expect(router.state.location.pathname).toBe('/products'));
  });
});
