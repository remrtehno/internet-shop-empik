# ADR-009: Frontend state in the URL, TanStack Query and React Hook Form (no Redux)

Status: accepted

## Context

The SPA has a filtered, sorted, paginated list that must survive reloads and be shareable; an editor whose fields
depend on the selected category; and bulk jobs whose progress is polled.

## Decision

* **URL search params** hold list state (`search, categoryId, status, attributeId, dictionaryValueId, sort, page,
  size`), parsed and sanitized by `listUrlState.ts`.
* **TanStack Query** holds server state: list and detail queries, dictionary search (infinite queries), bulk job
  polling (`refetchInterval` while PENDING/RUNNING), and invalidation after saves and finished jobs.
* **React Hook Form** holds editor state; dynamic attribute fields are registered per attribute id.
* **Local component state** for selection and dialogs.

## Reasoning

* Almost all state is either server data (cache with invalidation, retries, polling: exactly what TanStack Query
  does) or navigation state (belongs in the URL). What remains is small and local.
* URL state gives reload, back/forward and link sharing without extra code paths.
* React Hook Form keeps re-renders local to the changed field, which matters for forms with 20+ dynamic fields.

## Trade-offs

* Server state is spread over query keys; consistency depends on correct invalidation (covered by component tests,
  e.g. reload after a 409 conflict, and by the Playwright bulk scenario).
* URL parsing must defend against hand-edited values (unknown sort, negative page): handled by sanitizing and then
  replacing the URL with its canonical form.

## When Redux (or another client store) becomes preferable

Complex client-only state shared across distant screens (offline editing, undo/redo, multi-step wizards with drafts),
or when many independent features mutate the same client state.
