import type { CSSProperties } from 'react';
import { downloadJson } from '@/core/browser/downloadJson';
import { Icon } from '@/core/ui/Icon';
import type { AuditAnalytics, CountBucket } from '@/features/audit/model/types';
import { ExcelButton } from '../ExcelButton';
import './dashboard.css';

interface DashboardProps {
  data: AuditAnalytics | null;
  loading: boolean;
  error: string;
  onApplication: (key: string) => void;
  onPriority: (key: string) => void;
  onDay: (key: string) => void;
  onRetry: () => void;
}

const colors = [
  'var(--audit-chart-1)', 'var(--audit-chart-2)', 'var(--audit-chart-3)',
  'var(--audit-chart-4)', 'var(--audit-chart-5)', 'var(--audit-chart-6)',
];
const priorityIndex = new Map(['CRITICAL', 'HIGH', 'MEDIUM', 'NORMAL', 'LOW', 'INFO'].map((key, index) => [key, index]));
const priorityLabels: Record<string, string> = {
  CRITICAL: 'Crítica', HIGH: 'Alta', MEDIUM: 'Media', NORMAL: 'Normal', LOW: 'Baja', INFO: 'Informativa',
};
const actionLabels: Record<string, string> = {
  EXECUTE: 'Ejecución', READ: 'Consulta', CREATE: 'Creación', UPDATE: 'Actualización', DELETE: 'Eliminación', LOGIN: 'Inicio de sesión',
};
const integer = new Intl.NumberFormat('es-PE');
const decimal = new Intl.NumberFormat('es-PE', { maximumFractionDigits: 1 });
const date = new Intl.DateTimeFormat('es-PE', { day: '2-digit', month: 'short', timeZone: 'UTC' });
const dayMilliseconds = 86_400_000;

function dateLabel(value: string) {
  const timestamp = Date.parse(value + 'T12:00:00Z');
  return Number.isFinite(timestamp) ? date.format(timestamp) : value;
}

function dailyBuckets(data: AuditAnalytics) {
  const start = Date.parse(data.rangeStart + 'T12:00:00Z');
  const end = Date.parse(data.rangeEnd + 'T12:00:00Z');
  const length = Math.round((end - start) / dayMilliseconds) + 1;
  if (!Number.isFinite(length) || length < 1 || length > 90) {
    return { days: data.daily, sparse: length > 90 };
  }

  const counts = new Map(data.daily.map(bucket => [bucket.key, bucket.count]));
  const days = Array.from({ length }, (_, index) => {
    const key = new Date(start + index * dayMilliseconds).toISOString().slice(0, 10);
    return { key, count: counts.get(key) ?? 0 };
  });
  return { days, sparse: false };
}

function hourlyBuckets(buckets: CountBucket[]) {
  const counts = new Map(buckets.map(bucket => [bucket.key, bucket.count]));
  return Array.from({ length: 24 }, (_, hour) => {
    const key = String(hour).padStart(2, '0');
    return { key, count: counts.get(key) ?? 0 };
  });
}

function largestCount(buckets: CountBucket[]) {
  return buckets.reduce((highest, bucket) => Math.max(highest, bucket.count), 1);
}

function chartMaximum(buckets: CountBucket[]) {
  const step = largestCount(buckets) / 4;
  const magnitude = 10 ** Math.floor(Math.log10(step));
  const rounded = [1, 2, 5, 10].find(value => value * magnitude >= step) ?? 10;
  return Math.max(4, rounded * magnitude * 4);
}

function ChartHeading({ id, title, description, icon }: {
  id: string;
  title: string;
  description: string;
  icon: 'chart' | 'shield' | 'grid' | 'activity' | 'clock';
}) {
  return (
    <header className="telemetry-card-heading">
      <span className="telemetry-chart-icon"><Icon name={icon} /></span>
      <div>
        <h3 id={id}>{title}</h3>
        <p>{description}</p>
      </div>
    </header>
  );
}

function DailyChart({ data, loading, onDay }: Pick<DashboardProps, 'loading' | 'onDay'> & { data: AuditAnalytics }) {
  const { days, sparse } = dailyBuckets(data);
  const axisMax = chartMaximum(days);
  const divisions = [0, 1, 2, 3, 4];

  return (
    <article className="telemetry-card telemetry-volume" aria-labelledby="telemetry-volume-title">
      <ChartHeading id="telemetry-volume-title" title="Eventos por día" icon="chart"
        description={`${dateLabel(data.rangeStart)} – ${dateLabel(data.rangeEnd)} · ${data.timezone}`} />
      <div className="telemetry-daily">
        <div className="telemetry-axis" aria-hidden="true">
          {divisions.map(tick => (
            <span key={tick} style={{ top: `${tick * 25}%` }}>{decimal.format(axisMax * (4 - tick) / 4)}</span>
          ))}
        </div>
        <div className="telemetry-day-scroll" tabIndex={0} aria-label="Desplazar gráfico de eventos por día">
          <div className="telemetry-plot" style={{ minWidth: days.length * 42 }}>
            <div className="telemetry-gridlines" aria-hidden="true">
              {divisions.map(tick => <i key={tick} style={{ top: `${tick * 25}%` }} />)}
            </div>
            <div className="telemetry-days">
              {days.map(day => {
                const label = dateLabel(day.key);
                const height = `${day.count / axisMax * 100}%`;
                const description = `${label} · ${integer.format(day.count)} eventos`;
                return (
                  <button key={day.key} type="button" className="telemetry-day" disabled={loading}
                    onClick={() => onDay(day.key)} aria-label={`Filtrar ${description}`} title={description}>
                    <span className="telemetry-bar-space">
                      {day.count > 0 && <span className="telemetry-bar-value" style={{ bottom: height }}>{integer.format(day.count)}</span>}
                      <span className="telemetry-bar" data-empty={day.count === 0} style={{ height }} />
                    </span>
                    <span className="telemetry-day-label">{label}</span>
                  </button>
                );
              })}
            </div>
          </div>
        </div>
      </div>
      <footer className="telemetry-chart-foot">
        <span className="telemetry-legend"><i />Eventos registrados</span>
        <span>Selecciona una barra para consultar ese día</span>
      </footer>
      {data.undated > 0 && <p className="telemetry-note">{integer.format(data.undated)} eventos sin fecha BSON válida quedan fuera de los gráficos temporales.</p>}
      {sparse && (
        <p className="telemetry-note">En periodos extensos se muestran los días con actividad.</p>
      )}
    </article>
  );
}

function PriorityChart({ data, loading, onPriority }: Pick<DashboardProps, 'loading' | 'onPriority'> & { data: AuditAnalytics }) {
  let offset = 0;
  const segments = data.priorities.map((bucket, index) => {
    const share = bucket.count / data.summary.total * 100;
    const color = colors[priorityIndex.get(bucket.key) ?? (index % colors.length)];
    const start = Math.min(offset, 100);
    offset += share;
    return { ...bucket, share, color, start, end: Math.min(offset, 100) };
  });
  const stops = segments.map(segment => `${segment.color} ${segment.start}% ${segment.end}%`);
  stops.push(`var(--audit-surface-raised) ${Math.min(offset, 100)}% 100%`);

  return (
    <article className="telemetry-card telemetry-priority" aria-labelledby="telemetry-priority-title">
      <ChartHeading id="telemetry-priority-title" title="Prioridad de eventos" description="Participación en el periodo seleccionado" icon="shield" />
      <div className="telemetry-priorities">
        <div className="telemetry-ring-shell">
          <div className="telemetry-ring" style={{ background: `conic-gradient(${stops.join(', ')})` }} aria-hidden="true" />
          <div className="telemetry-ring-total"><strong>{integer.format(data.summary.total)}</strong><span>eventos</span></div>
        </div>
        <div className="telemetry-priority-list">
          {segments.map(segment => (
            <button type="button" className="telemetry-priority-row" key={segment.key}
              disabled={loading || segment.key === 'Sin dato'} onClick={() => onPriority(segment.key)}
              aria-label={`Filtrar prioridad ${priorityLabels[segment.key] ?? segment.key}: ${integer.format(segment.count)} eventos`}>
              <i style={{ background: segment.color }} />
              <span>{priorityLabels[segment.key] ?? segment.key}</span>
              <strong>{integer.format(segment.count)}</strong>
              <small>{decimal.format(segment.share)}%</small>
            </button>
          ))}
        </div>
      </div>
      <footer className="telemetry-chart-foot"><span>Selecciona una prioridad para filtrar</span></footer>
    </article>
  );
}

function DistributionChart({ buckets, data, loading, onSelect }: {
  buckets: CountBucket[];
  data: AuditAnalytics;
  loading: boolean;
  onSelect?: (key: string) => void;
}) {
  const applications = onSelect !== undefined;
  const id = applications ? 'telemetry-applications-title' : 'telemetry-actions-title';
  const paletteOffset = applications ? 0 : 1;
  const maximum = largestCount(buckets);

  return (
    <article className="telemetry-card telemetry-distribution" aria-labelledby={id}>
      <ChartHeading id={id} title={applications ? 'Aplicaciones de origen' : 'Acciones registradas'}
        description={applications ? 'Eventos por aplicación' : 'Composición de la actividad auditada'} icon={applications ? 'grid' : 'activity'} />
      <div className="telemetry-rank-list">
        {buckets.map((bucket, index) => {
          const key = applications ? bucket.key : (actionLabels[bucket.key] ?? bucket.key);
          const content = (
            <>
              <span className="telemetry-rank-label">{key}</span>
              <span className="telemetry-rank-track" aria-hidden="true">
                <i style={{ width: `${bucket.count / maximum * 100}%`, background: colors[(index + paletteOffset) % colors.length] }} />
              </span>
              <strong>{integer.format(bucket.count)}</strong>
              <small>{decimal.format(bucket.count / data.summary.total * 100)}%</small>
            </>
          );
          return onSelect ? (
            <button type="button" className="telemetry-rank-row" key={bucket.key}
              title={key} disabled={loading || bucket.key === 'Sin dato'} onClick={() => onSelect(bucket.key)}
              aria-label={`Filtrar aplicación ${key}: ${integer.format(bucket.count)} eventos`}>
              {content}
            </button>
          ) : (
            <div className="telemetry-rank-row" key={bucket.key} title={bucket.key}>{content}</div>
          );
        })}
      </div>
      <footer className="telemetry-chart-foot">
        <span>{applications ? 'Selecciona una aplicación para explorar sus eventos' : 'Conteos calculados sobre todos los eventos filtrados'}</span>
      </footer>
    </article>
  );
}

function HourlyChart({ data }: { data: AuditAnalytics }) {
  const hours = hourlyBuckets(data.hours);
  const peak = hours.reduce((busiest, hour) => hour.count > busiest.count ? hour : busiest, hours[0]);
  const maximum = largestCount(hours);

  return (
    <article className="telemetry-card telemetry-hourly" aria-labelledby="telemetry-hours-title">
      <div className="telemetry-hourly-heading">
        <ChartHeading id="telemetry-hours-title" title="Actividad durante el día" icon="clock"
          description={`Distribución acumulada por hora · ${data.timezone}`} />
        <span className="telemetry-peak">{peak.count > 0 ? `Mayor actividad ${peak.key}:00` : 'Sin fechas válidas'}</span>
      </div>
      <div className="telemetry-hour-scroll">
        <div className="telemetry-hours" role="list" aria-label="Eventos por hora">
          {hours.map(hour => {
            const description = `${hour.key}:00 – ${hour.key}:59 · ${integer.format(hour.count)} eventos`;
            const height = `${hour.count / maximum * 100}%`;
            return (
              <div className="telemetry-hour" key={hour.key} tabIndex={0} role="listitem" aria-label={description} title={description}
                data-peak={hour.count > 0 && hour.key === peak.key} style={{ '--hour-height': height } as CSSProperties}>
                <span className="telemetry-hour-bar"><i /></span>
                <small>{hour.key}</small>
              </div>
            );
          })}
        </div>
      </div>
      <footer className="telemetry-chart-foot"><span>Cada barra representa una hora del periodo seleccionado</span></footer>
    </article>
  );
}

export function Dashboard({ data, loading, error, onApplication, onPriority, onDay, onRetry }: DashboardProps) {
  return (
    <section className="telemetry-dashboard" aria-labelledby="telemetry-title" aria-busy={loading}>
      <header className="telemetry-heading">
        <h2 id="telemetry-title">Análisis de actividad</h2>
        <div className="telemetry-actions">
          <button type="button" className="telemetry-button" disabled={loading || !data}
            onClick={() => { if (data) downloadJson(data, 'audit-dashboard-estadisticas.json'); }}>
            <Icon name="download" /> JSON
          </button>
          <ExcelButton source={{ kind: 'analytics', data }} disabled={loading} label="Excel" />
        </div>
      </header>
      {error ? (
        <div className="telemetry-state" role="alert">
          <Icon name="alert" />
          <h3>No se pudieron cargar las estadísticas</h3>
          <p>{error}</p>
          <button type="button" className="telemetry-button" onClick={onRetry}>Reintentar</button>
        </div>
      ) : !data ? (
        <div className="telemetry-skeletons" role="status" aria-label="Cargando gráficos">
          <div /><div /><div /><div />
        </div>
      ) : data.summary.total === 0 ? (
        <div className="telemetry-state">
          <Icon name="search" />
          <h3>No hay eventos para graficar</h3>
          <p>Ajusta los filtros o selecciona otro periodo.</p>
        </div>
      ) : (
        <div className="telemetry-cards" data-refreshing={loading}>
          <DailyChart data={data} loading={loading} onDay={onDay} />
          <PriorityChart data={data} loading={loading} onPriority={onPriority} />
          <DistributionChart buckets={data.applications} data={data} loading={loading} onSelect={onApplication} />
          <DistributionChart buckets={data.actions} data={data} loading={loading} />
          <HourlyChart data={data} />
        </div>
      )}
    </section>
  );
}
