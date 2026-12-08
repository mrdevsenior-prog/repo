import { ApiError, requestJson } from '@/core/http/client';
import type {
  AuditAnalytics, AuditCatalogs, AuditEditableDocument, AuditPage, AuditSummary, SearchQuery,
} from '@/features/audit/model/types';

const apiBase = '/api/v1/audit';

function eventPath(uid: string): string {
  return `${apiBase}/events/${encodeURIComponent(uid)}`;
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
        requestJson<AuditPage>(`${apiBase}/events?${eventParams}`, { signal }),
        requestJson<AuditAnalytics>(`${apiBase}/analytics?${filterParams}`, { signal }),
      ]);
      return { page: result, summary: analytics.summary, analytics };
    }

    const [result, summary] = await Promise.all([
      requestJson<AuditPage>(`${apiBase}/events?${eventParams}`, { signal }),
      requestJson<AuditSummary>(`${apiBase}/summary?${filterParams}`, { signal }),
    ]);
    return { page: result, summary, analytics: null };
  },

  catalogs: (signal?: AbortSignal) => requestJson<AuditCatalogs>(`${apiBase}/catalogs`, { signal }),
  health: (signal?: AbortSignal) => requestJson<{ status: string }>(`${apiBase}/health`, { signal }),
  detail: (uid: string, signal?: AbortSignal) => requestJson<Record<string, unknown>>(eventPath(uid), { signal }),
  editable: (uid: string, signal?: AbortSignal) => requestJson<AuditEditableDocument>(`${eventPath(uid)}/editable`, { signal }),
  replace: (uid: string, body: AuditEditableDocument, signal?: AbortSignal) =>
    requestJson<Record<string, unknown>>(eventPath(uid), {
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
