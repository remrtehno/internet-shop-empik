export interface MockRequest {
  method: string;
  url: URL;
  body: unknown;
}

export interface MockResponse {
  status?: number;
  body?: unknown;
}

type Responder = (request: MockRequest) => MockResponse | Promise<MockResponse>;

interface Route {
  method: string;
  pattern: RegExp;
  respond: Responder;
}

/**
 * Stubs global fetch at the network boundary. Routes match on method + pathname (regex, anchored);
 * later registrations take precedence so tests can override defaults.
 */
export function createFetchMock() {
  const routes: Route[] = [];
  const requests: MockRequest[] = [];

  const fetchImpl = async (input: RequestInfo | URL, init?: RequestInit): Promise<Response> => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost');
    const method = (init?.method ?? 'GET').toUpperCase();
    const body = typeof init?.body === 'string' ? (JSON.parse(init.body) as unknown) : undefined;
    const request: MockRequest = { method, url, body };
    requests.push(request);

    const route = [...routes].reverse().find((r) => r.method === method && r.pattern.test(url.pathname));
    if (!route) {
      return json(404, { status: 404, code: 'NOT_FOUND', detail: `No mock for ${method} ${url.pathname}` });
    }
    const response = await route.respond(request);
    return json(response.status ?? 200, response.body);
  };

  const on = (method: string, path: string | RegExp, respond: Responder | object) => {
    const pattern = typeof path === 'string' ? new RegExp(`^${path.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}$`) : path;
    routes.push({
      method,
      pattern,
      respond: typeof respond === 'function' ? (respond as Responder) : () => ({ body: respond }),
    });
  };

  return {
    fetch: fetchImpl,
    requests,
    get: (path: string | RegExp, respond: Responder | object) => on('GET', path, respond),
    post: (path: string | RegExp, respond: Responder | object) => on('POST', path, respond),
    put: (path: string | RegExp, respond: Responder | object) => on('PUT', path, respond),
    requestsTo: (method: string, pathname: string) => requests.filter((r) => r.method === method && r.url.pathname === pathname),
  };
}

export type FetchMock = ReturnType<typeof createFetchMock>;

/** Responder with an explicit status; plain objects passed to get/post/put are always 200 bodies. */
export function reply(status: number, body?: unknown): Responder {
  return () => ({ status, body });
}

export function problem(status: number, code: string, detail: string, extra: Record<string, unknown> = {}): Responder {
  return reply(status, { type: 'about:blank', title: detail, status, code, detail, ...extra });
}

function json(status: number, body: unknown): Response {
  const contentType = status >= 400 ? 'application/problem+json' : 'application/json';
  return new Response(body === undefined ? null : JSON.stringify(body), { status, headers: { 'Content-Type': contentType } });
}

export function installFetchMock(): FetchMock {
  const mock = createFetchMock();
  vi.stubGlobal('fetch', vi.fn(mock.fetch));
  return mock;
}
