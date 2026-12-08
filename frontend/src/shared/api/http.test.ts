import { ApiError } from './ApiError';
import { apiGet, apiPut, buildUrl } from './http';

function stubFetch(response: Response) {
  const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(response);
  vi.stubGlobal('fetch', fetchMock);
  return fetchMock;
}

afterEach(() => vi.unstubAllGlobals());

describe('http client', () => {
  it('builds /api URLs and skips empty parameters', () => {
    expect(buildUrl('/products', { search: 'harry', categoryId: 12, status: undefined, page: 0, q: '' })).toBe(
      '/api/products?search=harry&categoryId=12&page=0',
    );
  });

  it('parses ProblemDetail responses into ApiError', async () => {
    stubFetch(
      new Response(
        JSON.stringify({
          status: 409,
          title: 'Conflict',
          detail: 'Product was modified by another user',
          code: 'VERSION_CONFLICT',
          currentVersion: 5,
        }),
        { status: 409, headers: { 'Content-Type': 'application/problem+json' } },
      ),
    );

    const error = await apiPut('/products/1', { name: 'x' }).catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ApiError);
    expect(error).toMatchObject({ status: 409, code: 'VERSION_CONFLICT', currentVersion: 5, detail: 'Product was modified by another user' });
  });

  it('maps network failures to a readable ApiError', async () => {
    vi.stubGlobal('fetch', vi.fn<typeof fetch>().mockRejectedValue(new TypeError('Failed to fetch')));
    await expect(apiGet('/categories')).rejects.toMatchObject({ status: 0, code: 'NETWORK_ERROR' });
  });
});
