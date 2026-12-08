import { expect, type Page } from '@playwright/test';
import type { CategoryAttribute } from './api';

/**
 * Dynamic attribute inputs are addressed by their stable element id (attribute-<id>): generated
 * attribute names are not guaranteed to be unique, so a label could match several fields.
 */
export const attributeInput = (page: Page, attribute: CategoryAttribute) => page.locator(`#attribute-${attribute.id}`);

export async function fillAttribute(page: Page, attribute: CategoryAttribute): Promise<void> {
  switch (attribute.type) {
    case 'TEXT':
      await attributeInput(page, attribute).fill('E2E text');
      return;
    case 'NUMBER':
      await attributeInput(page, attribute).fill('42');
      return;
    case 'BOOLEAN':
      await page.locator(`[aria-labelledby="attribute-${attribute.id}-label"]`).getByRole('button', { name: 'Yes' }).click();
      return;
    case 'DICTIONARY': {
      await attributeInput(page, attribute).click();
      const option = page.getByRole('listbox').getByRole('option').first();
      await option.click();
      return;
    }
  }
}

export async function chooseCategory(page: Page, path: string): Promise<void> {
  const combobox = page.getByRole('combobox', { name: 'Category' });
  await combobox.fill(path);
  await page.getByRole('option', { name: path, exact: true }).click();
  await expect(combobox).toHaveValue(path);
}

export async function chooseStatus(page: Page, status: 'Draft' | 'Active'): Promise<void> {
  await page.getByRole('combobox', { name: 'Status' }).click();
  await page.getByRole('option', { name: new RegExp(`^${status}`) }).click();
}

/** The saved status shown in the editor header (the status select reads "Active — …", so exact text is unambiguous). */
export const savedStatus = (page: Page, label: 'Draft' | 'Active') => page.getByRole('main').getByText(label, { exact: true });
