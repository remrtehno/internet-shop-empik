export interface FieldError {
  field: string | null;
  attributeId: number | null;
  code: string;
  message: string;
}

export interface ExistingValue {
  id: number;
  value: string;
}

export interface ProblemDetail {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  instance?: string;
  code?: string;
  errors?: FieldError[];
  currentVersion?: number;
  existingValue?: ExistingValue;
}

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly detail: string;
  readonly errors: FieldError[];
  readonly currentVersion: number | undefined;
  readonly existingValue: ExistingValue | undefined;

  constructor(status: number, problem: ProblemDetail) {
    const detail = problem.detail ?? problem.title ?? `Request failed with status ${status}`;
    super(detail);
    this.name = 'ApiError';
    this.status = status;
    this.code = problem.code ?? (status === 0 ? 'NETWORK_ERROR' : 'UNKNOWN_ERROR');
    this.detail = detail;
    this.errors = Array.isArray(problem.errors) ? problem.errors : [];
    this.currentVersion = problem.currentVersion;
    this.existingValue = problem.existingValue;
  }
}

export function isApiError(error: unknown, code?: string): error is ApiError {
  return error instanceof ApiError && (code === undefined || error.code === code);
}

export function errorMessage(error: unknown): string {
  if (error instanceof ApiError) return error.detail;
  if (error instanceof Error) return error.message;
  return 'Unexpected error';
}
