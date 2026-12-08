import { useState } from 'react';
import type { ProductFilters, ProductListItem } from '../../entities/product/types';
import { filterKey } from './listUrlState';

/** What a bulk operation will target: explicit ids, or every product matching a filter snapshot. */
export type BulkTarget =
  | { mode: 'IDS'; productIds: number[] }
  | { mode: 'FILTER'; filters: ProductFilters; totalCount: number };

interface SelectionState {
  /** Filter set the selection belongs to; a different filter set invalidates the selection. */
  key: string;
  ids: ReadonlySet<number>;
  allMatching: { filters: ProductFilters; totalCount: number } | null;
}

const emptySelection = (key: string): SelectionState => ({ key, ids: new Set(), allMatching: null });

export function useProductSelection(filters: ProductFilters) {
  const key = filterKey(filters);
  const [state, setState] = useState<SelectionState>(() => emptySelection(key));
  const [clearedByFilterChange, setClearedByFilterChange] = useState(false);

  // Filters changed (by the user, back/forward navigation or a shared link): the previous selection
  // no longer describes what the user sees, so drop it rather than target an unexpected dataset.
  if (state.key !== key) {
    const hadSelection = state.ids.size > 0 || state.allMatching !== null;
    setState(emptySelection(key));
    setClearedByFilterChange(hadSelection);
  }

  const isSelected = (id: number) => state.allMatching !== null || state.ids.has(id);

  const toggle = (id: number) => {
    setClearedByFilterChange(false);
    setState((current) => {
      const ids = new Set(current.ids);
      if (ids.has(id)) ids.delete(id);
      else ids.add(id);
      return { ...current, ids };
    });
  };

  const isPageSelected = (rows: readonly ProductListItem[]) =>
    rows.length > 0 && rows.every((row) => isSelected(row.id));
  const isPagePartiallySelected = (rows: readonly ProductListItem[]) =>
    !isPageSelected(rows) && rows.some((row) => isSelected(row.id));

  const togglePage = (rows: readonly ProductListItem[]) => {
    setClearedByFilterChange(false);
    setState((current) => {
      if (current.allMatching) return emptySelection(current.key);
      const ids = new Set(current.ids);
      const allSelected = rows.every((row) => ids.has(row.id));
      for (const row of rows) {
        if (allSelected) ids.delete(row.id);
        else ids.add(row.id);
      }
      return { ...current, ids };
    });
  };

  const selectAllMatching = (totalCount: number) =>
    setState((current) => ({ ...current, ids: new Set(), allMatching: { filters, totalCount } }));

  const clear = () => {
    setClearedByFilterChange(false);
    setState(emptySelection(key));
  };

  const count = state.allMatching ? state.allMatching.totalCount : state.ids.size;

  const target: BulkTarget | null = state.allMatching
    ? { mode: 'FILTER', filters: state.allMatching.filters, totalCount: state.allMatching.totalCount }
    : state.ids.size > 0
      ? { mode: 'IDS', productIds: [...state.ids] }
      : null;

  return {
    count,
    allMatching: state.allMatching !== null,
    target,
    clearedByFilterChange,
    dismissClearedNotice: () => setClearedByFilterChange(false),
    isSelected,
    toggle,
    isPageSelected,
    isPagePartiallySelected,
    togglePage,
    selectAllMatching,
    clear,
  };
}

export type ProductSelection = ReturnType<typeof useProductSelection>;
