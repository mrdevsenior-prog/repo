import { useEffect, useState } from 'react';
import type { FormEvent, MouseEvent } from 'react';
import { downloadJson } from '@/core/browser/downloadJson';
import { ApiError } from '@/core/http/client';
import { useTheme } from '@/core/theme/useTheme';
import { Icon } from '@/core/ui/Icon';
import { api, errorMessage } from '../api/client';
import { dayRange, emptyFilters, presetRange, priorityLabel, readSearch, serializeFilters, toApiQuery } from '../model/search';
import type { Period, SortKey, View } from '../model/search';
import type { AuditAnalytics, AuditCatalogs, AuditPage as AuditResultPage, AuditSummary } from '../model/types';
import { Dashboard } from './dashboard/Dashboard';
import { ExcelButton } from './ExcelButton';
import { EventDetail } from './events/EventDetail';
import { EventTable, Paginator } from './events/EventTable';
import './audit-page.css';

type Results = { page: AuditResultPage; summary: AuditSummary; analytics: AuditAnalytics | null };

const emptyCatalogs: AuditCatalogs = { applications: [], priorities: [] };
const formatter = new Intl.NumberFormat('es-PE');
const timeFormatter = new Intl.DateTimeFormat('es-PE', { hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23', timeZone: 'America/Lima' });

const periods = [ ['all', 'Todos'], ['today', 'Hoy'], ['7', '7 días'], ['30', '30 días'] ] as const;
const links = [ ['dashboard', 'Dashboard', 'chart'], ['events', 'Eventos de auditoría', 'list'] ] as const;
const metrics = [
  { key: 'total', label: 'Eventos encontrados', icon: 'list', tone: 'red', caption: 'Registros que coinciden con la consulta' },
  { key: 'applications', label: 'Aplicaciones', icon: 'grid', tone: 'blue', caption: 'Aplicaciones presentes en los resultados' },
  { key: 'highPriority', label: 'Alta prioridad', icon: 'alert', tone: 'amber', caption: 'Eventos HIGH y CRITICAL' },
  { key: 'today', label: 'Eventos de hoy', icon: 'clock', tone: 'violet', caption: 'Registrados hoy, hora de Lima' },
] as const;

function menuOptions(values: string[], selected: string): string[] {
  return selected && !values.includes(selected) ? [selected, ...values] : values;
}

export function AuditPage() {
  const [initial] = useState(() => readSearch(location.search));
  const [filters, setFilters] = useState(initial.filters);
  const [period, setPeriod] = useState<Period>(initial.period);
  const [showDates, setShowDates] = useState(initial.hasDates);
  const [showDashboardFilters, setShowDashboardFilters] = useState(false);
  const [request, setRequest] = useState(initial.request);
  const [result, setResult] = useState<Results | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [connection, setConnection] = useState<'checking' | 'up' | 'down'>('checking');
  const [healthRevision, setHealthRevision] = useState(0);
  const [catalogs, setCatalogs] = useState(emptyCatalogs);
  const [lastUpdated, setLastUpdated] = useState<Date | null>(null);
  const [detailUid, setDetailUid] = useState('');
  const { mode, toggle } = useTheme();
  const { view } = request;
  const isDashboard = view === 'dashboard';
  const isDark = mode === 'dark';
  const activeCount = [request.q, request.application, request.priority, request.from, request.to].filter(value => value.trim()).length;
  const page = result?.page ?? null;

  useEffect(() => {
    const query = toApiQuery(request);
    if (!query) {
      setError('Revisa las fechas: desde debe ser anterior a hasta.');
      setLoading(false);
      return;
    }

    const controller = new AbortController();
    const params = serializeFilters(request);
    history.replaceState(history.state, '', `${location.pathname}?${params}${location.hash}`);
    setLoading(true);
    setError('');
    void api.search(query, request.view === 'dashboard', controller.signal).then(next => {
      if (controller.signal.aborted) return;
      setResult(next);
      setConnection('up');
      setLastUpdated(new Date());
    }).catch((cause: unknown) => {
      if (controller.signal.aborted) return;
      setResult(null);
      setError(errorMessage(cause));
      if (cause instanceof ApiError && (cause.status === 503 || cause.status === 0)) setConnection('down');
    }).finally(() => {
      if (!controller.signal.aborted) setLoading(false);
    });
    return () => controller.abort();
  }, [request]);

  useEffect(() => {
    const controller = new AbortController();
    void api.health(controller.signal).then(() => {
      if (!controller.signal.aborted) setConnection('up');
    }).catch(() => {
      if (!controller.signal.aborted) setConnection('down');
    });
    void api.catalogs(controller.signal).then(next => {
      if (!controller.signal.aborted) setCatalogs(next);
    }).catch(() => {
      if (!controller.signal.aborted) setCatalogs(emptyCatalogs);
    });
    return () => controller.abort();
  }, [healthRevision]);

  function applyFilters(values = filters) {
    setFilters(values);
    setRequest(current => ({ ...current, ...values, page: 0 }));
  }

  function navigate(next: View, event?: MouseEvent<HTMLAnchorElement>) {
    if (event && (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey)) return;
    event?.preventDefault();
    setRequest(current => ({
      ...current, ...filters, view: next, page: 0,
      ...(next === 'dashboard' ? { sort: 'timestamp', direction: 'desc' } as const : {}),
    }));
  }

  function refresh(resetPage = false) {
    setHealthRevision(value => value + 1);
    setRequest(current => ({ ...current, ...filters, page: resetPage ? 0 : current.page }));
  }

  function selectPeriod(next: Exclude<Period, 'custom'>) {
    setPeriod(next);
    setShowDates(false);
    applyFilters({ ...filters, ...presetRange(next) });
  }

  function filterDay(day: string) {
    setPeriod('custom');
    setShowDates(true);
    applyFilters({ ...filters, ...dayRange(day) });
  }

  function selectSort(sort: SortKey) {
    setRequest(current => ({
      ...current, ...filters, sort, page: 0,
      direction: current.sort === sort && current.direction === 'asc' ? 'desc' : 'asc',
    }));
  }

  function selectPage(index: number, size = request.size) {
    setRequest(current => ({ ...current, ...filters, page: index, size }));
  }

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    applyFilters();
  }

  function clearFilters() {
    setShowDates(false);
    setPeriod('all');
    applyFilters(emptyFilters);
  }

  function closeDetail(changes?: { updated: boolean; uid: string }) {
    setDetailUid('');
    if (changes?.updated) refresh(true);
  }

  return (
    <div className="audit-shell">
      <aside className="audit-sidebar" aria-label="Navegación principal">
        <a className="audit-brand" href="/" aria-label="Scotiabank Log Audit, inicio">
          <span className="audit-wordmark"><img src="/brand/scotiabank-wordmark.png" width="534" height="93" alt="Scotiabank" /></span>
          <span className="audit-brand-title">Log Audit <small>TAPP</small></span>
        </a>
        <nav>
          {links.map(([key, label, icon]) => (
            <a key={key} className="audit-nav-link" href={`/?view=${key}`} aria-current={view === key ? 'page' : undefined} onClick={event => navigate(key, event)}>
              <Icon name={icon} /><span>{label}</span>
            </a>
          ))}
        </nav>
      </aside>

      <div className="audit-workspace">
        <header className="audit-topbar">
          <a className="audit-topbar-brand" href="/" aria-label="Scotiabank Log Audit, inicio">
            <img src="/brand/scotiabank-emblem.png" width="400" height="400" alt="Scotiabank" />
          </a>
          <div className="audit-breadcrumb">Auditoría <Icon name="chevron" /><strong>{isDashboard ? 'Dashboard' : 'Eventos'}</strong></div>
          <div className="audit-topbar-actions">
            <nav className="audit-view-switch" aria-label="Seleccionar vista">
              <button type="button" aria-current={isDashboard ? 'page' : undefined} onClick={() => navigate('dashboard')}>Dashboard</button>
              <button type="button" aria-current={!isDashboard ? 'page' : undefined} onClick={() => navigate('events')}>Eventos</button>
            </nav>
            <button type="button" className="button audit-theme-toggle" onClick={toggle} aria-pressed={isDark} aria-label="Modo oscuro" title={isDark ? 'Cambiar a modo claro' : 'Cambiar a modo oscuro'}>
              <Icon name={isDark ? 'sun' : 'moon'} /><span>{isDark ? 'Modo claro' : 'Modo oscuro'}</span>
            </button>
          </div>
        </header>

        <main className="audit-main">
          <header className="audit-page-heading">
            <div>
              <h1>{isDashboard ? 'Dashboard de auditoría' : 'Eventos de auditoría'}</h1>
              <p>{isDashboard ? 'Actividad y distribución de eventos según los filtros.' : 'Busca eventos y abre su detalle para editarlos.'}</p>
            </div>
            <button type="button" className="button audit-refresh" onClick={() => refresh()} disabled={loading} aria-label="Actualizar">
              <Icon name="refresh" /><span>Actualizar</span>
            </button>
          </header>

          <div className="audit-overview">
            <h2>Vista general <span>Según los filtros aplicados</span></h2>
            <span className={`audit-connection audit-connection--${connection}`} role="status">
              <span />{connection === 'up' ? 'MongoDB conectado' : connection === 'down' ? 'Sin conexión a datos' : 'Comprobando conexión'}
            </span>
          </div>

          <section className="audit-stats" aria-label="Resumen de la consulta">
            {metrics.map(metric => (
              <div className="audit-stat" key={metric.key}>
                <span className="audit-stat-label">{metric.label}</span>
                <span className={`audit-stat-icon audit-stat-icon--${metric.tone}`}><Icon name={metric.icon} /></span>
                <strong>{result ? formatter.format(result.summary[metric.key]) : '—'}</strong>
                <span className="audit-stat-caption">{metric.caption}</span>
              </div>
            ))}
          </section>

          <section className="audit-filter-panel" aria-labelledby="filters-title">
            <div className="audit-filter-heading">
              <h2 id="filters-title"><Icon name="filter" /> {isDashboard ? 'Periodo de análisis' : 'Filtrar eventos'} {activeCount > 0 && <span className="audit-count">{activeCount}</span>}</h2>
              <div className="audit-filter-actions">
                {isDashboard && <button type="button" className="button" onClick={() => setShowDashboardFilters(visible => !visible)} aria-expanded={showDashboardFilters}>
                  {showDashboardFilters ? 'Ocultar filtros' : 'Más filtros'}
                </button>}
                <button type="button" className="button" onClick={clearFilters} disabled={loading || !activeCount}>Limpiar filtros</button>
              </div>
            </div>
            <form onSubmit={submit}>
              {(!isDashboard || showDashboardFilters) && (
                <div className="audit-filter-fields">
                  <label className="audit-field audit-search-field">
                    <span>Buscar evento</span>
                    <span className="audit-search-input"><Icon name="search" /><input value={filters.q} onChange={event => setFilters({ ...filters, q: event.target.value })} placeholder="Usuario, operación, documento o UID" maxLength={120} autoComplete="off" /></span>
                  </label>
                  <label className="audit-field">
                    <span>Aplicación</span>
                    <select value={filters.application} onChange={event => setFilters({ ...filters, application: event.target.value })}>
                      <option value="">Todas las aplicaciones</option>
                      {menuOptions(catalogs.applications, filters.application).map(application => <option key={application} value={application}>{application}</option>)}
                    </select>
                  </label>
                  <label className="audit-field">
                    <span>Prioridad</span>
                    <select value={filters.priority} onChange={event => setFilters({ ...filters, priority: event.target.value })}>
                      <option value="">Todas las prioridades</option>
                      {menuOptions(catalogs.priorities, filters.priority).map(priority => <option key={priority} value={priority}>{priorityLabel(priority)}</option>)}
                    </select>
                  </label>
                  <button className="button button--primary audit-search-button" type="submit" disabled={loading}><Icon name="search" /> Consultar</button>
                </div>
              )}
              <div className="audit-period-row">
                <span className="audit-period-label"><Icon name="calendar" /> Periodo</span>
                <div className="audit-period-options" role="group" aria-label="Periodo de consulta">
                  {periods.map(([key, label]) => <button key={key} type="button" aria-pressed={period === key && !showDates} onClick={() => selectPeriod(key)}>{label}</button>)}
                  <button type="button" aria-expanded={showDates} aria-pressed={period === 'custom' || showDates} onClick={() => setShowDates(visible => !visible)}>Personalizar</button>
                </div>
                <span className="audit-timezone">Hora de Lima · UTC−05</span>
              </div>
              {showDates && (
                <div className="audit-date-fields">
                  <label className="audit-field"><span>Desde (incluido)</span><input type="datetime-local" value={filters.from} onChange={event => { setPeriod('custom'); setFilters({ ...filters, from: event.target.value }); }} /></label>
                  <label className="audit-field"><span>Hasta (excluido)</span><input type="datetime-local" value={filters.to} onChange={event => { setPeriod('custom'); setFilters({ ...filters, to: event.target.value }); }} /></label>
                  {isDashboard && !showDashboardFilters && <button type="submit" className="button button--primary" disabled={loading}>Consultar</button>}
                </div>
              )}
            </form>
            {isDashboard && (filters.application || filters.priority || filters.q) && (
              <div className="audit-filter-chips" aria-label="Filtros de análisis">
                {filters.application && <button type="button" onClick={() => applyFilters({ ...filters, application: '' })}>Aplicación: {filters.application} <Icon name="close" /></button>}
                {filters.priority && <button type="button" onClick={() => applyFilters({ ...filters, priority: '' })}>Prioridad: {priorityLabel(filters.priority)} <Icon name="close" /></button>}
                {filters.q && <button type="button" onClick={() => applyFilters({ ...filters, q: '' })}>Búsqueda: {filters.q} <Icon name="close" /></button>}
              </div>
            )}
          </section>

          {isDashboard && <Dashboard data={result?.analytics ?? null} loading={loading} error={error}
            onApplication={application => applyFilters({ ...filters, application })}
            onPriority={priority => applyFilters({ ...filters, priority })} onDay={filterDay} onRetry={() => refresh()} />}

          <section className="audit-results" aria-labelledby="results-title" aria-busy={loading}>
            <header className="audit-results-heading">
              <div>
                <h2 id="results-title">{isDashboard ? 'Eventos del periodo' : 'Registro de eventos'} <span className="audit-count audit-count--neutral">{page ? formatter.format(page.total) : '—'}</span></h2>
                <p>{isDashboard ? 'Vista previa de 5 registros. Abre un evento para ver su detalle.' : 'Abre un evento para consultarlo o editarlo. Las descargas incluyen esta página.'}</p>
              </div>
              {isDashboard ? <button className="button" type="button" onClick={() => navigate('events')}>Ver todos <Icon name="arrow" /></button> : (
                <div className="audit-export-actions">
                  <button className="button" type="button" disabled={loading || !page?.items.length} title="Descargar esta página en JSON" onClick={() => page && downloadJson(page, `audit-eventos-pagina-${page.page + 1}.json`)}><Icon name="download" /> JSON</button>
                  <ExcelButton source={{ kind: 'page', data: page }} disabled={loading || !page?.items.length} label="Excel" />
                </div>
              )}
            </header>

            <div className="audit-loading-track" aria-hidden="true">{loading && <span />}</div>
            {error ? (
              <div className="audit-empty audit-empty--error" role="alert">
                <span><Icon name="alert" /></span><h3>No pudimos completar la consulta</h3><p>{error}</p>
                <button className="button" type="button" onClick={() => refresh()}><Icon name="refresh" /> Reintentar</button>
              </div>
            ) : !loading && !page?.items.length ? (
              <div className="audit-empty">
                <span><Icon name="search" /></span><h3>No encontramos eventos</h3><p>Prueba con otro periodo o ajusta los filtros de búsqueda.</p>
                <button className="button" type="button" onClick={clearFilters}>Limpiar filtros</button>
              </div>
            ) : (
              <>
                <EventTable items={isDashboard ? (page?.items ?? []).slice(0, 5) : page?.items ?? []} sort={request.sort} direction={request.direction} onSort={selectSort} onOpen={setDetailUid} />
                {loading && !page && <p className="audit-initial-loading" role="status">Consultando tus eventos…</p>}
                {!isDashboard && <Paginator total={page?.total ?? 0} index={request.page} size={request.size} disabled={loading} onChange={selectPage} />}
              </>
            )}
            <div className="audit-results-footer" aria-live="polite">
              {lastUpdated ? `Última actualización ${timeFormatter.format(lastUpdated)}` : 'Esperando primera consulta'}
            </div>
          </section>
          <footer className="audit-page-footer">Scotiabank · Log Audit TAPP</footer>
        </main>
      </div>

      {detailUid && <EventDetail key={detailUid} uid={detailUid} onClose={closeDetail} />}
    </div>
  );
}
