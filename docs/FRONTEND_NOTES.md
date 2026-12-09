# Frontend notes

React 19 + TypeScript 5.9 (strict, `noUncheckedIndexedAccess`) + Vite 7.3 + MUI 7.3 + React Router 7
(data router) + TanStack Query 5 + React Hook Form 7. Tests: Vitest 3.2 + Testing Library (jsdom), Playwright
1.65 (Chromium). Implemented against the REST contract in [`ARCHITECTURE.md`](ARCHITECTURE.md) §4.

## Commands (run in `frontend/`)

| Command | Purpose |
|---|---|
| `npm ci` | Install from the committed lockfile (`frontend/.npmrc` pins the public npm registry). |
| `npm run dev` | Dev server on <http://localhost:5173>, proxies `/api` to `http://localhost:8080` (override with `VITE_API_PROXY_TARGET`). |
| `npm run build` | `tsc -b && vite build` (strict type check, then bundle into `dist/`). |
| `npm run typecheck` | Type check only (app, tests, Playwright config and specs). |
| `npm test` | Vitest unit/component tests. |
| `npm run test:e2e` | Playwright against `E2E_BASE_URL` (default `http://localhost:3080`, the compose frontend). First run: `npx playwright install chromium`. |

Docker: `docker build -t catalog-frontend ./frontend` builds with `npm ci` and serves `dist/` from nginx:1.27-alpine.
nginx: SPA fallback, `/api/` proxied to `http://backend:8080` (prefix kept), gzip, immutable caching for hashed
assets, `GET /healthz` → 200 for the container healthcheck (`wget -qO- http://localhost/healthz`).

## Structure

```
frontend/src/
  app/                 AppLayout (AppBar "Product Catalog"), routes, QueryClient defaults, MUI theme, providers
  entities/
    attribute/         types, GET /attributes hook, formValue.ts (form <-> typed API values),
                       fields/ AttributeField + Text/Number/Boolean/Dictionary/MultiValue fields
    category/          types, hooks, CategorySelector (autocomplete over full paths)
    dictionary/        search (infinite query), ids resolution, create mutation,
                       DictionaryValueAutocomplete, CreateDictionaryValueDialog
    product/           types (incl. shared ProductFilters model), list/detail/save hooks,
                       ProductStatusChip, CompletenessIndicator
  features/
    product-list/      ProductListPage, ProductFilters, ProductTable, SelectionBar,
                       listUrlState.ts (URL parse/sanitize/serialize), useProductSelection.ts
    product-editor/    ProductEditorPage, ProductForm, DynamicAttributeForm, ValidationErrors,
                       ConflictDialog, formModel.ts
    bulk-update/       BulkUpdateDialog, BulkJobProgress, BulkJobPage, api.ts (job/poll hooks)
  shared/
    api/               fetch client (`/api` base), ApiError (parsed ProblemDetail), page types
    components/        ConfirmDialog, ErrorState, NotFoundPage, SnackbarProvider, VisuallyHidden
    hooks/             useDebouncedValue, useUnsavedChangesGuard (useBlocker + beforeunload)
    utils/             EAN check digit, date/number formatting
  test/                fetch mock (network boundary), fixtures, renderApp (real routes in a memory router)
frontend/e2e/          Playwright specs + support (API helpers, runtime category discovery, UI helpers)
```

Attribute fields live in `entities/attribute` rather than in the editor feature because the bulk update dialog
reuses them.

## State management

* **URL** is the source of truth for the list: `search, categoryId, status, attributeId + dictionaryValueId,
  sort, page, size`. `listUrlState.ts` parses and sanitizes (unknown sort → `updatedAt,desc`, invalid page/size →
  defaults, `attributeId` only together with `dictionaryValueId`), then replaces a malformed URL with its canonical
  form. Sort/page/size are always written explicitly, so a shared link is self-describing
  (`/products?search=harry&status=ACTIVE&sort=name,asc&page=0&size=25`). Filter changes reset `page` to 0. Search
  typing is debounced (300 ms) and uses `replace` history entries; other filter changes push entries.
* **TanStack Query** holds server state. List queries use `placeholderData: keepPreviousData`; the product detail
  query has `staleTime: Infinity` and no focus refetch, so the editor form is only reset when the server state
  actually changes (initial load, save response, explicit reload). 4xx errors are not retried.
* **React Hook Form** holds editor state. Attribute values are stored under `attributes.a<id>` (numeric keys would
  be treated as array indices) as arrays: raw strings for TEXT/NUMBER, booleans, `{id, value}` for DICTIONARY.
* **Local state**: selection, dialogs, the not-yet-applied attribute choice of the dictionary filter.

## Behaviour decisions

* **Selection** is scoped to the current filter set. Explicit ids persist across pages and sort changes; any filter
  change (including back/forward navigation) clears the selection and shows "Selection cleared because the filters
  changed." Selecting the whole page offers "Select all N matching products", which switches to filter mode and
  stores a snapshot of the filters (never ids). Bulk requests send `{mode: IDS, productIds}` or
  `{mode: FILTER, filters}`.
* **Editor request body** is the full desired state: every attribute applicable to the selected category, typed
  values, blanks removed, `[]` for unset. `version` only on PUT.
* **Required attributes** are marked with an asterisk and "Required for ACTIVE". DRAFT saves are never blocked by
  missing attributes; when the status is ACTIVE a warning lists missing required attributes, but the backend decides.
  Client-side blocking rules are limited to name, EAN format/check digit, category and parseable numbers.
* **Category change**: the new category's attributes are fetched first; if filled attributes would not exist in the
  new category a confirmation lists them ("These values will be discarded"). Cancel keeps the old category; confirm
  clears those values, keeps shared ones and shows new fields. A newer selection made while attributes load wins.
* **Errors**: 422 `errors[]` are attached to fields by `attributeId` (dynamic fields) or `field`
  (`name`, `ean`, `categoryId`, `status`) and summarised in a `ValidationErrors` alert. 409 `EAN_ALREADY_EXISTS` is
  shown on the EAN field. 409 `VERSION_CONFLICT` opens `ConflictDialog` ("Reload latest" refetches and resets the
  form; "Keep editing" keeps local edits, and saving again conflicts until reloaded).
* **Dictionary autocomplete**: 300 ms debounce, `GET /dictionaries/{id}/values?query=&page=&size=20`, more pages are
  loaded on listbox scroll or when keyboard highlight reaches the last option. Results are keyed by query string,
  so stale responses never show for a newer query. Existing selections come from `dictionaryValues` in the product
  payload; the list filter restored from a URL resolves its label via `?ids=`.
* **Creating dictionary values**: "New" next to each dictionary field opens a dialog pre-filled with the typed text.
  201 selects the new value; 409 with `existingValue` selects the existing one and says so.
* **Unsaved changes**: router navigation is blocked with a confirm dialog while the form is dirty; reload/close is
  guarded by `beforeunload`.
* **Bulk jobs**: after `202` the app navigates to `/bulk-jobs/:id`, which polls every 1 s while
  `PENDING`/`RUNNING` and stops at `COMPLETED`/`FAILED`; problem items (`outcome=PROBLEMS`) are paginated and polled
  every 2 s while running. Product queries are invalidated when a finished state is first observed.

## Deviations from / additions to the contract

* **EAN length**: the first version of the contract said "8–14 digits"; the backend `EanValidator` accepts only
  GTIN lengths 8, 12, 13 and 14. The contract was corrected and the client check mirrors the backend.
* `DICTIONARY_VALUE_ALREADY_EXISTS` always carries `existingValue` (`{id, value}`), including for concurrent creates
  (`DictionaryService.create` uses `INSERT ... ON CONFLICT DO NOTHING` and then loads the existing row). The dialog
  still handles a 409 without it defensively by asking the user to pick the value from search.
* Multivalued BOOLEAN attributes are rejected by the schema (`ck_attribute_boolean_single_valued`); the boolean field
  edits a single value.

## Verification status

* `npm run build`, `npm test` (Vitest) and `npx playwright test --list` were run and pass.
* `docker build -t catalog-frontend ./frontend` succeeds; the container reports `healthy`, serves SPA routes, gzips
  assets, and proxies `/api/...` with the prefix and query string to a stub `backend:8080` on a user-defined network.
* The Playwright suite was first developed against a throwaway in-memory mock of the contract (not committed).
  Afterwards all six scenarios were run against the real `docker compose` stack with the generated small dataset
  (`npx playwright test`, Chromium): 6 passed.
* `npm audit` reports advisories in Vitest 3.2's dev-only dependencies (`@vitest/mocker`, `tinypool`), fixed only
  in Vitest 5. Vitest 3.2 was the requested version; nothing from it ships in the production bundle.
