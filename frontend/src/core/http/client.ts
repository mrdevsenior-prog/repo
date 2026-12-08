interface ErrorResponse {
  code?: string;
  message?: string;
}

export class ApiError extends Error {
  readonly code?: string;

  constructor(readonly status: number, readonly body?: ErrorResponse) {
    super(body?.message || `HTTP ${status}`);
    this.name = 'ApiError';
    this.code = body?.code;
  }
}

export async function requestJson<T>(path: string, options: RequestInit = {}): Promise<T> {
  const headers = new Headers(options.headers);
  if (!headers.has('Accept')) headers.set('Accept', 'application/json');

  let response: Response;
  try {
    response = await fetch(path, { ...options, headers });
  } catch (error) {
    if (options.signal?.aborted) throw error;
    throw new ApiError(0);
  }

  if (!response.ok) {
    const payload: unknown = await response.json().catch(() => null);
    const details = payload && typeof payload === 'object' ? payload as Record<string, unknown> : {};
    throw new ApiError(response.status, {
      code: typeof details.code === 'string' ? details.code : undefined,
      message: typeof details.message === 'string' ? details.message : undefined,
    });
  }
  return response.json() as Promise<T>;
}
