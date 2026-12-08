import type { SearchQuery } from './types';

export type View = 'dashboard' | 'events';
export type Period = 'all' | 'today' | '7' | '30' | 'custom';
export type SortKey = 'timestamp' | 'account' | 'application' | 'priority';
export type Filters = Pick<SearchQuery, 'q' | 'application' | 'priority' | 'from' | 'to'>;
export type AuditQueryState = Filters & Pick<SearchQuery, 'page' | 'size' | 'direction'> & { view: View; sort: SortKey };

export const emptyFilters: Filters = { q: '', application: '', priority: '', from: '', to: '' };

const priorityLabels: Record<string, string> = {
  HIGH: 'Alta', CRITICAL: 'Crítica', MEDIUM: 'Media', NORMAL: 'Normal', LOW: 'Baja', INFO: 'Informativa',
};

export function priorityLabel(priority: string): string {
  return priorityLabels[priority] || priority || 'Sin prioridad';
}

export function dayRange(day: string, count = 1): Pick<Filters, 'from' | 'to'> {
  const start = new Date(`${day}T00:00:00Z`);
  const end = new Date(start);
  start.setUTCDate(start.getUTCDate() - count + 1);
  end.setUTCDate(end.getUTCDate() + 1);
  return { from: start.toISOString().slice(0, 16), to: end.toISOString().slice(0, 16) };
}

export function presetRange(period: Exclude<Period, 'custom'>): Pick<Filters, 'from' | 'to'> {
  if (period === 'all') return { from: '', to: '' };
  const limaDay = new Date(Date.now() - 5 * 3_600_000).toISOString().slice(0, 10);
  return dayRange(limaDay, period === 'today' ? 1 : Number(period));
}

export function readSearch(search: string) {
  const params = new URLSearchParams(search);
  const view: View = params.get('view') === 'events' ? 'events' : 'dashboard';
  const filters: Filters = {
    q: params.get('q') ?? '', application: params.get('application') ?? '', priority: params.get('priority') ?? '',
    from: params.get('from') ?? '', to: params.get('to') ?? '',
  };
  const hasDates = params.has('from') || params.has('to');
  const defaultWeek = view === 'dashboard' && !hasDates && !['q', 'application', 'priority'].some(key => params.has(key));
  const period: Period = hasDates ? 'custom' : defaultWeek ? '7' : 'all';
  const values = defaultWeek ? { ...filters, ...presetRange('7') } : filters;
  const request: AuditQueryState = { ...values, view, page: 0, size: 10, sort: 'timestamp', direction: 'desc' };
  return { filters: values, period, hasDates, request };
}

export function toApiQuery(request: AuditQueryState): SearchQuery | null {
  const { view: _view, from, to, q, ...rest } = request;
  const fromDate = from ? new Date(`${from}-05:00`) : null;
  const toDate = to ? new Date(`${to}-05:00`) : null;
  if ((fromDate && Number.isNaN(fromDate.getTime())) || (toDate && Number.isNaN(toDate.getTime())) || (fromDate && toDate && fromDate >= toDate)) {
    return null;
  }
  return { ...rest, q: q.trim(), from: fromDate?.toISOString() ?? '', to: toDate?.toISOString() ?? '' };
}

export function serializeFilters({ view, q, application, priority, from, to }: AuditQueryState): URLSearchParams {
  const params = new URLSearchParams({ view });
  for (const [key, value] of Object.entries({ q, application, priority, from, to })) {
    if (value.trim()) params.set(key, value.trim());
  }
  return params;
}
