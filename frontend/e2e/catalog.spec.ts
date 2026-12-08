import { createProduct, getProduct, uniqueEan, uniqueName } from './support/api';
import { expect, test } from './support/test';
import { attributeInput, chooseCategory, chooseStatus, fillAttribute, savedStatus } from './support/ui';

test.describe('Product catalog', () => {
  test('creates an incomplete DRAFT product', async ({ page, catalog }) => {
    const name = uniqueName('E2E draft');
    const ean = uniqueEan();

    await page.goto('/products/new');
    await page.getByRole('textbox', { name: 'Name' }).fill(name);
    await page.getByRole('textbox', { name: 'EAN' }).fill(ean);
    await chooseCategory(page, catalog.category.path);
    await expect(page.getByRole('region', { name: 'Required attributes' })).toBeVisible();

    await page.getByRole('button', { name: 'Create product' }).click();

    await expect(page).toHaveURL(/\/products\/\d+$/);
    await expect(page.getByRole('heading', { name })).toBeVisible();
    await expect(savedStatus(page, 'Draft')).toBeVisible();
    await expect(page.getByText(`0/${catalog.required.length}`, { exact: true })).toBeVisible();
    await expect(page.getByRole('textbox', { name: 'EAN' })).toHaveValue(ean);
  });

  test('fills required attributes and activates the product', async ({ page, request, catalog }) => {
    const product = await createProduct(request, catalog, { name: uniqueName('E2E activate'), status: 'DRAFT', complete: false });

    await page.goto(`/products/${product.id}`);
    await expect(page.getByRole('heading', { name: product.name })).toBeVisible();
    for (const attribute of catalog.required) await fillAttribute(page, attribute);
    await chooseStatus(page, 'Active');
    await page.getByRole('button', { name: 'Save', exact: true }).click();

    await expect(page.getByText(`Product “${product.name}” saved`)).toBeVisible();
    await expect(savedStatus(page, 'Active')).toBeVisible();
    await expect(page.getByText(`${catalog.required.length}/${catalog.required.length}`, { exact: true })).toBeVisible();
    expect((await getProduct(request, product.id)).status).toBe('ACTIVE');
  });

  test('rejects removing a required attribute from an ACTIVE product', async ({ page, request, catalog }) => {
    const product = await createProduct(request, catalog, { name: uniqueName('E2E invalidate'), status: 'ACTIVE', complete: true });
    const field = attributeInput(page, catalog.requiredInput);

    await page.goto(`/products/${product.id}`);
    await expect(field).not.toHaveValue('');
    const original = await field.inputValue();
    await field.fill('');
    await page.getByRole('button', { name: 'Save', exact: true }).click();

    const summary = page.getByRole('alert').filter({ hasText: catalog.requiredInput.name });
    await expect(summary).toBeVisible();
    await expect(savedStatus(page, 'Active')).toBeVisible();

    const stored = await getProduct(request, product.id);
    expect(stored.status).toBe('ACTIVE');
    expect(stored.version).toBe(product.version);

    page.once('dialog', (dialog) => void dialog.accept());
    await page.reload();
    await expect(attributeInput(page, catalog.requiredInput)).toHaveValue(original);
  });

  test('keeps list filters in the URL across a reload', async ({ page, request, catalog }) => {
    const product = await createProduct(request, catalog, { name: uniqueName('E2E filter'), status: 'DRAFT', complete: false });

    await page.goto('/products');
    await page.getByRole('textbox', { name: 'Search products by name or EAN' }).fill(product.name);
    await chooseStatus(page, 'Draft');
    await chooseCategory(page, catalog.category.path);

    const row = page.getByRole('row', { name: new RegExp(product.name) });
    await expect(row).toBeVisible();
    await expect(page).toHaveURL(/status=DRAFT/);
    await expect(page).toHaveURL(new RegExp(`categoryId=${catalog.category.id}`));
    await expect(page).toHaveURL(/search=/);
    const url = page.url();

    await page.reload();

    expect(page.url()).toBe(url);
    await expect(page.getByRole('textbox', { name: 'Search products by name or EAN' })).toHaveValue(product.name);
    await expect(page.getByRole('combobox', { name: 'Status' })).toHaveText('Draft');
    await expect(page.getByRole('combobox', { name: 'Category' })).toHaveValue(catalog.category.path);
    await expect(row).toBeVisible();
    await expect(page.getByRole('table', { name: 'Products' }).getByRole('row')).toHaveCount(2);
  });

  test('creates a dictionary value from the editor', async ({ page, request, catalog }) => {
    const product = await createProduct(request, catalog, { name: uniqueName('E2E dictionary'), status: 'DRAFT', complete: false });
    const value = uniqueName('E2E Value');
    const attribute = catalog.dictionary;

    await page.goto(`/products/${product.id}`);
    await page.getByRole('button', { name: `Create new ${attribute.name} value` }).first().click();
    const dialog = page.getByRole('dialog', { name: `New ${attribute.name} value` });
    await dialog.getByRole('textbox', { name: 'Value' }).fill(value);
    await dialog.getByRole('button', { name: 'Create value' }).click();

    await expect(page.getByText(`“${value}” created and selected`)).toBeVisible();
    const field = attributeInput(page, attribute);
    if (attribute.multiValued) await expect(page.getByRole('button', { name: value })).toBeVisible();
    else await expect(field).toHaveValue(value);

    await page.getByRole('button', { name: 'Save', exact: true }).click();
    await expect(page.getByText(`Product “${product.name}” saved`)).toBeVisible();
    const stored = await getProduct(request, product.id);
    expect(stored.attributes.find((a) => a.attributeId === attribute.id)?.dictionaryValues?.map((v) => v.value)).toContain(value);

    // A case/whitespace variant is recognised as the existing value instead of creating a duplicate.
    await page.getByRole('button', { name: `Create new ${attribute.name} value` }).first().click();
    await dialog.getByRole('textbox', { name: 'Value' }).fill(`  ${value.toUpperCase()} `);
    await dialog.getByRole('button', { name: 'Create value' }).click();
    await expect(page.getByText(`“${value}” already existed and has been selected`)).toBeVisible();
  });

  test('runs a bulk update and shows its results', async ({ page, request, catalog }) => {
    const prefix = uniqueName('E2E bulk');
    const products = [
      await createProduct(request, catalog, { name: `${prefix} A`, status: 'DRAFT', complete: false }),
      await createProduct(request, catalog, { name: `${prefix} B`, status: 'DRAFT', complete: false }),
    ];
    const bulkValue = uniqueName('Bulk text');

    await page.goto(`/products?search=${encodeURIComponent(prefix)}`);
    await expect(page.getByRole('table', { name: 'Products' }).getByRole('row')).toHaveCount(3);
    await page.getByRole('checkbox', { name: 'Select all products on this page' }).check();
    await expect(page.getByText('2 products selected')).toBeVisible();
    await page.getByRole('button', { name: 'Bulk update' }).click();

    const dialog = page.getByRole('dialog', { name: 'Bulk update' });
    await expect(dialog.getByText('Target: 2 selected products')).toBeVisible();
    await dialog.getByRole('combobox', { name: 'Attribute' }).fill(catalog.bulkTarget.name);
    await page.getByRole('option', { name: `${catalog.bulkTarget.name} text`, exact: true }).click();
    await attributeInput(page, catalog.bulkTarget).fill(bulkValue);
    await dialog.getByRole('button', { name: 'Update 2 products' }).click();

    await expect(page).toHaveURL(/\/bulk-jobs\/\d+$/);
    await expect(page.getByText('Completed', { exact: true })).toBeVisible({ timeout: 30_000 });
    await expect(page.getByText('Processed 2 of 2 products')).toBeVisible();
    await expect(page.getByText('No problems — every product was updated.')).toBeVisible();

    for (const product of products) {
      const stored = await getProduct(request, product.id);
      expect(stored.attributes.find((a) => a.attributeId === catalog.bulkTarget.id)?.values).toEqual([bulkValue]);
      expect(stored.version).toBeGreaterThan(product.version);
    }
  });
});