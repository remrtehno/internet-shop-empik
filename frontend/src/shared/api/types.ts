export interface Page<T> {
  items: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface Slice<T> {
  items: T[];
  page: number;
  size: number;
  hasNext: boolean;
}
