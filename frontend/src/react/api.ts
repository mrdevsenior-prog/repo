export interface AuditEvent {
  uid: string;
  accountName: string;
  applicationCode: string;
  operationNumber: string;
  action: string;
  category: string;
  priority: string;
  eventType: string;
  eventTimestamp: string | null;
  description: string;
}

export interface AuditPage { items: AuditEvent[]; total: number; page: number; size: number }
export interface AuditSummary { total: number; applications: number; highPriority: number; today: number }
export interface AuditCatalogs { applications: string[]; priorities: string[] }
export interface CountBucket { key: string; count: number }

export interface AuditAnalytics {
  summary: AuditSummary;
  daily: CountBucket[];
  applications: CountBucket[];
  priorities: CountBucket[];
  actions: CountBucket[];
  hours: CountBucket[];
  undated: number;
  rangeStart: string;
  rangeEnd: string;
  timezone: string;
  generatedAt: string;
}

export interface SearchQuery {
  q: string;
  application: string;
  priority: string;
  from: string;
  to: string;
  page: number;
  size: number;
  sort: string;
  direction: 'asc' | 'desc';
}

export interface AuditEditableDocument {
  expectedRevision: number;
  document: string;
}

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

const apiBase = '/api/v1/audit';

async function request<T>(path: string, options: RequestInit = {}): Promise<T> {
  let response: Response;
  try {
    response = await fetch(`${apiBase}${path}`, {
      ...options,
      headers: { Accept: 'application/json', ...options.headers },
    });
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

function eventPath(uid: string): string {
  return `/events/${encodeURIComponent(uid)}`;
}

export const api = {
  async search(query: SearchQuery, withAnalytics = false, signal?: AbortSignal) {
    const { page, size, sort, direction, ...filters } = query;
    const filterParams = new URLSearchParams();
    for (const [name, value] of Object.entries(filters)) {
      if (value !== '') filterParams.set(name, value);
    }
    const eventParams = new URLSearchParams(filterParams);
    eventParams.set('page', String(page));
    eventParams.set('size', String(size));
    if (sort !== '') eventParams.set('sort', sort);
    eventParams.set('direction', direction);

    if (withAnalytics) {
      const [result, analytics] = await Promise.all([
        request<AuditPage>(`/events?${eventParams}`, { signal }),
        request<AuditAnalytics>(`/analytics?${filterParams}`, { signal }),
      ]);
      return { page: result, summary: analytics.summary, analytics };
    }

    const [result, summary] = await Promise.all([
      request<AuditPage>(`/events?${eventParams}`, { signal }),
      request<AuditSummary>(`/summary?${filterParams}`, { signal }),
    ]);
    return { page: result, summary, analytics: null };
  },

  catalogs: (signal?: AbortSignal) => request<AuditCatalogs>('/catalogs', { signal }),
  health: (signal?: AbortSignal) => request<{ status: string }>('/health', { signal }),
  detail: (uid: string, signal?: AbortSignal) => request<Record<string, unknown>>(eventPath(uid), { signal }),
  editable: (uid: string, signal?: AbortSignal) => request<AuditEditableDocument>(`${eventPath(uid)}/editable`, { signal }),
  replace: (uid: string, body: AuditEditableDocument, signal?: AbortSignal) =>
    request<Record<string, unknown>>(eventPath(uid), {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
      signal,
    }),
};

export function errorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.body?.message) return error.body.message;
    if (error.status === 0) return 'No se pudo conectar con la aplicación. Comprueba que el servidor esté iniciado.';
    if (error.status === 404) return 'No se encontró el evento solicitado.';
    if (error.status === 503) return 'MongoDB no está disponible. Verifica la conexión e inténtalo nuevamente.';
  }
  return 'No se pudo completar la consulta. Inténtalo nuevamente.';
}

export function downloadJson(value: unknown, filename: string): void {
  const file = new Blob([JSON.stringify(value, null, 2)], { type: 'application/json;charset=utf-8' });
  const url = URL.createObjectURL(file);
  const link = document.createElement('a');
  link.href = url;
  link.download = filename;
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}
