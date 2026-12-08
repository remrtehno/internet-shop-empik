export interface Category {
  id: number;
  name: string;
  parentId: number | null;
  path: string;
  depth: number;
}
