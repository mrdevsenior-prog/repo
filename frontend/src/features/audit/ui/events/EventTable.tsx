import { Icon } from '@/core/ui/Icon';
import { priorityLabel } from '../../model/search';
import type { SortKey } from '../../model/search';
import type { AuditEvent, SearchQuery } from '../../model/types';

const formatter = new Intl.NumberFormat('es-PE');
const dateFormatter = new Intl.DateTimeFormat('es-PE', { day: '2-digit', month: 'short', year: 'numeric', timeZone: 'America/Lima' });
const timeFormatter = new Intl.DateTimeFormat('es-PE', { hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23', timeZone: 'America/Lima' });

const tableColumns: { label: string; sort?: SortKey }[] = [
  { label: 'Fecha y hora', sort: 'timestamp' }, { label: 'Evento / Operación' }, { label: 'Usuario', sort: 'account' },
  { label: 'Aplicación', sort: 'application' }, { label: 'Prioridad', sort: 'priority' }, { label: 'Acciones' },
];

export function EventTable({ items, sort, direction, onSort, onOpen }: {
  items: AuditEvent[]; sort: SortKey; direction: SearchQuery['direction'];
  onSort: (key: SortKey) => void; onOpen: (uid: string) => void;
}) {
  return (
    <div className="audit-table-scroll" role="region" aria-label="Tabla de eventos" tabIndex={0}>
      <table className="audit-event-table">
        <thead><tr>{tableColumns.map(column => {
          const key = column.sort;
          const current = key === sort;
          return <th key={column.label} scope="col" aria-sort={current ? direction === 'asc' ? 'ascending' : 'descending' : undefined}>
            {key ? <button type="button" onClick={() => onSort(key)}>{column.label}{current && <span aria-hidden="true">{direction === 'asc' ? '↑' : '↓'}</span>}</button> : column.label}
          </th>;
        })}</tr></thead>
        <tbody>{items.map((event, index) => {
          const timestamp = event.eventTimestamp ? new Date(event.eventTimestamp) : null;
          const date = timestamp && !Number.isNaN(timestamp.getTime()) ? timestamp : null;
          const label = event.operationNumber || event.uid;
          const tone = ['HIGH', 'CRITICAL'].includes(event.priority) ? 'high' : event.priority === 'LOW' ? 'low' : 'default';
          return <tr key={event.uid || `${label}-${index}`} data-openable={Boolean(event.uid)} tabIndex={event.uid ? 0 : undefined} aria-label={`Evento ${label || 'sin identificador'}`}
            onClick={() => event.uid && onOpen(event.uid)} onKeyDown={key => {
              if (key.target === key.currentTarget && event.uid && (key.key === 'Enter' || key.key === ' ')) {
                key.preventDefault();
                onOpen(event.uid);
              }
            }}>
            <td>{date ? <><time dateTime={date.toISOString()}>{dateFormatter.format(date)}</time><span className="audit-cell-secondary audit-mono">{timeFormatter.format(date)}</span></> : 'Sin fecha'}</td>
            <td><strong className="audit-event-title" title={event.description}>{event.description || event.action || 'Evento de auditoría'}</strong><span className="audit-cell-secondary audit-mono">{label || 'Sin identificador'}</span></td>
            <td>{event.accountName || '—'}<span className="audit-cell-secondary">{event.action || '—'}</span></td>
            <td><span className="audit-application-badge">{event.applicationCode || 'Sin código'}</span></td>
            <td><span className={`audit-priority audit-priority--${tone}`} title={event.priority}>{priorityLabel(event.priority)}</span></td>
            <td><button type="button" className="button audit-detail-button" disabled={!event.uid} aria-label={`Ver detalle de ${label}`} onClick={click => { click.stopPropagation(); onOpen(event.uid); }}><Icon name="file" /> Ver detalle</button></td>
          </tr>;
        })}</tbody>
      </table>
    </div>
  );
}

export function Paginator({ total, index, size, disabled, onChange }: {
  total: number; index: number; size: number; disabled: boolean;
  onChange: (index: number, size?: number) => void;
}) {
  const lastIndex = Math.max(0, Math.ceil(total / size) - 1);
  const first = total ? Math.min(index * size + 1, total) : 0;
  const last = Math.min((index + 1) * size, total);
  return <nav className="audit-pagination" aria-label="Paginación de eventos">
    <label>Eventos por página <select value={size} disabled={disabled} onChange={event => {
      const next = Number(event.target.value);
      onChange(Math.floor(index * size / next), next);
    }}>{[10, 25, 50, 100].map(option => <option key={option}>{option}</option>)}</select></label>
    <span aria-live="polite">{formatter.format(first)}–{formatter.format(last)} de {formatter.format(total)}</span>
    <div className="audit-pagination-buttons">
      <button type="button" className="icon-button" aria-label="Primera página" title="Primera página" disabled={disabled || index === 0} onClick={() => onChange(0)}>«</button>
      <button type="button" className="icon-button" aria-label="Página anterior" title="Página anterior" disabled={disabled || index === 0} onClick={() => onChange(index - 1)}>‹</button>
      <button type="button" className="icon-button" aria-label="Página siguiente" title="Página siguiente" disabled={disabled || index >= lastIndex} onClick={() => onChange(index + 1)}>›</button>
      <button type="button" className="icon-button" aria-label="Última página" title="Última página" disabled={disabled || index >= lastIndex} onClick={() => onChange(lastIndex)}>»</button>
    </div>
  </nav>;
}
