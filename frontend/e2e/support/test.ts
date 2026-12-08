import { test as base } from '@playwright/test';
import { discoverCatalog, type CatalogFixture } from './api';

export const test = base.extend<object, { catalog: CatalogFixture }>({
  catalog: [
    async ({ playwright }, use) => {
      const request = await playwright.request.newContext({ baseURL: process.env.E2E_BASE_URL ?? 'http://localhost:3080' });
      await use(await discoverCatalog(request));
      await request.dispose();
    },
    { scope: 'worker', timeout: 120_000 },
  ],
});

export { expect } from '@playwright/test';
