import { ApiError, type ProblemDetail } from './ApiError';

const BASE_PATH = '/api';

export type QueryParams = Record<string, string | number | boolean | null | undefined>;

export function buildUrl(path: string, params?: QueryParams): string {
  const search = new URLSearchParams();
  if (params) {
    for (const [key, value] of Object.entries(params)) {
      if (value !== undefined && value !== null && value !== '') search.set(key, String(value));
    }
  }
  const query = search.toString();
  return `${BASE_PATH}${path}${query ? `?${query}` : ''}`;
}

async function parseBody(response: Response): Promise<unknown> {
  const text = await response.text();
  if (!text) return undefined;
  try {
    return JSON.parse(text) as unknown;
  } catch {
    return text;
  }
}

async function request<T>(method: string, url: string, body?: unknown, signal?: AbortSignal): Promise<T> {
  let response: Response;
  try {
    response = await fetch(url, {
      method,
      headers: body === undefined ? { Accept: 'application/json' } : { Accept: 'application/json', 'Content-Type': 'application/json' },
      body: body === undefined ? undefined : JSON.stringify(body),
      signal,
    });
  } catch (error) {
    if (error instanceof DOMException && error.name === 'AbortError') throw error;
    throw new ApiError(0, { detail: 'The server could not be reached. Check your connection and try again.' });
  }

  const payload = await parseBody(response);
  if (!response.ok) {
    const problem: ProblemDetail = payload !== null && typeof payload === 'object' ? (payload as ProblemDetail) : {};
    throw new ApiError(response.status, problem);
  }
  return payload as T;
}

export function apiGet<T>(path: string, params?: QueryParams, signal?: AbortSignal): Promise<T> {
  return request<T>('GET', buildUrl(path, params), undefined, signal);
}

export function apiPost<T>(path: string, body: unknown): Promise<T> {
  return request<T>('POST', buildUrl(path), body);
}

export function apiPut<T>(path: string, body: unknown): Promise<T> {
  return request<T>('PUT', buildUrl(path), body);
}
