import { useId, useMemo, useRef, useState, type Ref } from 'react';
import { Icon } from '@/core/ui/Icon';
import { EventArrayEditor } from './EventArrayEditor';
import './event-edit-form.css';

type AuditDocument = Record<string, unknown>;
type FieldPath = readonly string[];
type NumericKind = 'number' | '$numberInt' | '$numberLong' | '$numberDouble' | '$numberDecimal';
export type EventEditView = 'fields' | 'arrays';

interface EventEditFormProps {
  document: string;
  onChange: (document: string) => void;
  disabled: boolean;
  firstFieldRef: Ref<HTMLInputElement>;
  view: EventEditView;
  onViewChange: (view: EventEditView) => void;
  onShowAdvanced: () => void;
}

interface ChannelField {
  path: FieldPath;
  label: string;
  value: unknown;
}

interface ArrayField {
  path: FieldPath;
  rows: unknown[];
}

interface ScalarInputProps {
  value: unknown;
  onChange: (value: unknown) => void;
  inputRef?: Ref<HTMLInputElement>;
  required?: boolean;
  multiline?: boolean;
  ariaLabel?: string;
}

const priorities = [
  ['LOW', 'Baja'], ['MEDIUM', 'Media'], ['NORMAL', 'Normal'],
  ['HIGH', 'Alta'], ['CRITICAL', 'Crítica'], ['INFO', 'Informativa'],
] as const;
const priorityCodes = new Map([['LOW', '00'], ['MEDIUM', '10'], ['HIGH', '20']]);
const eventFields = [
  ['Usuario / cuenta', 'account_name'], ['Identificador de sesión', 'session_identifier'],
  ['Acción', 'audit_action'], ['Categoría', 'event_category'], ['Tipo de evento', 'event_type'],
] as const;
const operationFields = [
  ['Aplicación', 'app_code'], ['Número de operación', 'operation_number'],
] as const;
const channelLabels = new Map([
  ['key', 'Clave'], ['value', 'Valor'], ['description', 'Descripción'], ['header', 'Encabezado'],
  ['channel_payload_detail', 'Detalle'], ['channel_payload_header', 'Cabecera'], ['event_message', 'Operación'],
]);
const channelDetailColumns = ['key', 'value'] as const;
const directDetailPath = ['event_message', 'channel_payload_detail'];
const headerDetailPath = ['event_message', 'channel_payload_header', 'channel_payload_detail'];
const numericKinds = ['$numberInt', '$numberLong', '$numberDouble', '$numberDecimal'] as const;
const numericPattern = /^-?(?:\d+(?:\.\d*)?|\.\d+)(?:e[+-]?\d+)?$/i;
const uidPattern = '.*\\S.*';
const limaDateTime = new Intl.DateTimeFormat('en-CA', {
  timeZone: 'America/Lima', year: 'numeric', month: '2-digit', day: '2-digit',
  hour: '2-digit', minute: '2-digit', second: '2-digit', fractionalSecondDigits: 3,
  hourCycle: 'h23',
});

function isRecord(value: unknown): value is AuditDocument {
  return value !== null && typeof value === 'object' && !Array.isArray(value);
}

function isEditableRecord(value: unknown): value is AuditDocument {
  return isRecord(value) && !Object.keys(value).some(key => key.startsWith('$'));
}

function fieldLabel(key: string): string {
  return channelLabels.get(key) ?? key.replaceAll('_', ' ');
}

function readField(value: unknown, key: string): unknown {
  return isRecord(value) && Object.hasOwn(value, key) ? value[key] : undefined;
}

function replaceField(current: unknown, path: FieldPath, next: unknown): unknown {
  if (!path.length) return next;
  const [key, ...remaining] = path;
  if (current !== null && current !== undefined && !isRecord(current)) return current;
  return { ...current, [key]: replaceField(readField(current, key), remaining, next) };
}

function bsonNumber(value: unknown) {
  if (typeof value === 'number') return { kind: 'number' as const, text: String(value) };
  if (!isRecord(value) || Object.keys(value).length !== 1) return null;
  const kind = numericKinds.find(key => Object.hasOwn(value, key));
  return kind && typeof value[kind] === 'string' ? { kind, text: value[kind] } : null;
}

function numericValue(raw: string, kind: NumericKind): unknown {
  const input = raw.trim();
  if (input === '') return undefined;
  if (kind === '$numberInt' || kind === '$numberLong') {
    if (!/^-?\d+$/.test(input)) return undefined;
    const integer = BigInt(input);
    const limit = kind === '$numberInt' ? 2n ** 31n : 2n ** 63n;
    return integer >= -limit && integer < limit ? { [kind]: integer.toString() } : undefined;
  }
  if (kind !== 'number' && ['NaN', 'Infinity', '-Infinity'].includes(input)) return { [kind]: input };
  if (!numericPattern.test(input)) return undefined;
  if (kind === '$numberDecimal') return { [kind]: input };
  const value = Number(input);
  if (!Number.isFinite(value)) return undefined;
  return kind === 'number' ? value : { [kind]: input };
}

function NumericInput({ kind, text, onChange, ariaLabel }: {
  kind: NumericKind; text: string; onChange: (value: unknown) => void; ariaLabel?: string;
}) {
  const [entered, setEntered] = useState({ value: text, source: text });
  if (entered.source !== text) setEntered({ value: text, source: text });
  return <input type="text" inputMode="decimal" value={entered.value} aria-label={ariaLabel} onChange={event => {
    const raw = event.currentTarget.value;
    const value = numericValue(raw, kind);
    setEntered({ value: raw, source: text });
    event.currentTarget.setCustomValidity(value === undefined ? 'Ingresa un número dentro del rango permitido.' : '');
    if (value !== undefined) onChange(value);
  }} />;
}

function ScalarInput({ value, onChange, inputRef, required = false, multiline = false, ariaLabel }: ScalarInputProps) {
  if (!required && typeof value === 'boolean') {
    return <select aria-label={ariaLabel} value={String(value)} onChange={event => onChange(event.currentTarget.value === 'true')}>
      <option value="true">Sí</option>
      <option value="false">No</option>
    </select>;
  }

  const number = required ? null : bsonNumber(value);
  if (number) return <NumericInput {...number} onChange={onChange} ariaLabel={ariaLabel} />;
  if (!required && value !== null && value !== undefined && typeof value !== 'string') {
    return <input value="Disponible en JSON avanzado" aria-label={ariaLabel} disabled />;
  }

  const text = typeof value === 'string' ? value : '';
  if (multiline) return <textarea value={text} rows={3} onChange={event => onChange(event.currentTarget.value)} />;
  return <input ref={inputRef} type="text" value={text} required={required} aria-label={required ? 'UID' : ariaLabel}
    pattern={required ? uidPattern : undefined} maxLength={required ? 200 : undefined}
    onChange={event => onChange(event.currentTarget.value)} />;
}

function dateParts(timestamp: number): string {
  const date = new Date(timestamp);
  if (!Number.isFinite(date.getTime())) return '';
  const parts = Object.fromEntries(limaDateTime.formatToParts(date).map(({ type, value }) => [type, value]));
  return parts.year.padStart(4, '0') + '-' + parts.month + '-' + parts.day +
    'T' + parts.hour + ':' + parts.minute + ':' + parts.second + '.' + parts.fractionalSecond;
}

function bsonDate(value: unknown) {
  if (typeof value === 'string' && /^\d{4}-\d{2}-\d{2}T.+(?:Z|[+-]\d{2}:?\d{2})$/i.test(value)) {
    const timestamp = Date.parse(value);
    return Number.isFinite(timestamp) ? { source: 'string', timestamp } : null;
  }
  if (!isRecord(value) || Object.keys(value).length !== 1) return null;
  const date = value.$date;
  if (typeof date === 'string') return { source: 'relaxed', timestamp: Date.parse(date) };
  if (isRecord(date) && typeof date.$numberLong === 'string') {
    return { source: 'canonical', timestamp: Number(date.$numberLong) };
  }
  return null;
}

function resolveLimaDate(value: string): number {
  const localTime = Date.parse(value + 'Z');
  const approximate = localTime + 5 * 3_600_000;
  const zoneTime = Date.parse(dateParts(approximate) + 'Z');
  const timestamp = approximate + localTime - zoneTime;
  return Date.parse(dateParts(timestamp) + 'Z') === localTime ? timestamp : NaN;
}

function DateInput({ value, onChange, ariaLabel }: { value: unknown; onChange: (value: unknown) => void; ariaLabel?: string }) {
  const bson = bsonDate(value);
  const initialSource = useRef(bson?.source);
  const local = bson ? dateParts(bson.timestamp) : '';
  if (value !== null && value !== undefined && value !== '' && !local) {
    return <input value="Disponible en JSON avanzado" aria-label={ariaLabel} disabled />;
  }
  return <input type="datetime-local" step="0.001" value={local} aria-label={ariaLabel} onChange={event => {
    const input = event.currentTarget;
    if (input.validity.badInput) return;
    if (!input.value) {
      input.setCustomValidity('');
      onChange(null);
      return;
    }
    const timestamp = resolveLimaDate(input.value);
    input.setCustomValidity(Number.isFinite(timestamp) ? '' : 'Ingresa una fecha y hora válida para Lima.');
    if (!Number.isFinite(timestamp)) return;
    const source = bson?.source ?? initialSource.current;
    if (source === 'string') onChange(new Date(timestamp).toISOString());
    else if (source === 'relaxed') onChange({ $date: new Date(timestamp).toISOString() });
    else onChange({ $date: { $numberLong: String(timestamp) } });
  }} />;
}

function collectChannelFields(value: unknown, path: FieldPath, labels: string[]): ChannelField[] {
  if (bsonNumber(value) || bsonDate(value) || value === null || typeof value === 'boolean' || typeof value === 'string') {
    return [{ path, label: labels.join(' · '), value }];
  }
  if (!isEditableRecord(value)) return [];
  return Object.entries(value).flatMap(([key, child]) =>
    collectChannelFields(child, [...path, key], [...labels, fieldLabel(key)]));
}

function collectArrays(value: unknown, path: FieldPath = []): ArrayField[] {
  if (Array.isArray(value)) return [{ path, rows: value }];
  if (!isEditableRecord(value)) return [];
  return Object.entries(value).flatMap(([key, child]) => collectArrays(child, [...path, key]));
}

function samePath(path: FieldPath, target: FieldPath): boolean {
  return path.length === target.length && path.every((part, index) => part === target[index]);
}

function arrayLabel(path: FieldPath): string {
  if (samePath(path, directDetailPath)) return 'Detalle del canal';
  if (samePath(path, headerDetailPath)) return 'Detalle de cabecera';
  const contextualPath = path[0] === 'event_message' && path.length > 1 ? path.slice(1) : path;
  return contextualPath.map(fieldLabel).join(' · ');
}

function arrayOrder(path: FieldPath): number {
  if (samePath(path, directDetailPath)) return 0;
  if (samePath(path, headerDetailPath)) return 1;
  return 2;
}

function ArrayCell({ value, onChange, label, defaultColumns }: {
  value: unknown;
  onChange: (value: unknown) => void;
  label: string;
  defaultColumns?: readonly string[];
}) {
  const wasDate = useRef(Boolean(bsonDate(value)));
  if (Array.isArray(value)) {
    return (
      <details className="event-array-nested">
        <summary>{value.length === 1 ? '1 elemento' : `${value.length} elementos`}</summary>
        <EventArrayEditor label={label} rows={value} onChange={onChange} renderCell={renderArrayCell} defaultColumns={defaultColumns} />
      </details>
    );
  }
  if (isEditableRecord(value)) {
    const entries = Object.entries(value);
    if (!entries.length) return <span className="event-array-empty-object">Sin campos</span>;
    return (
      <details className="event-array-nested">
        <summary>{entries.length === 1 ? '1 campo' : `${entries.length} campos`}</summary>
        <div className="event-array-nested-fields">
          {entries.map(([key, child]) => (
            <div className="event-edit-field" key={key}>
              <span>{fieldLabel(key)}</span>
              <ArrayCell label={`${label} · ${fieldLabel(key)}`} value={child}
                defaultColumns={key === 'channel_payload_detail' ? channelDetailColumns : undefined}
                onChange={next => onChange({ ...value, [key]: next })} />
            </div>
          ))}
        </div>
      </details>
    );
  }
  return (
    <div className="event-edit-field">
      {bsonDate(value) || (wasDate.current && value === null)
        ? <DateInput value={value} onChange={onChange} ariaLabel={label} />
        : <ScalarInput value={value} onChange={onChange} ariaLabel={label} />}
    </div>
  );
}

function renderArrayCell(value: unknown, onChange: (value: unknown) => void, label: string) {
  return <ArrayCell value={value} onChange={onChange} label={label} />;
}

export function EventEditForm({
  document, onChange, disabled, firstFieldRef, view, onViewChange, onShowAdvanced,
}: EventEditFormProps) {
  const id = useId();
  const [arraySelection, setArraySelection] = useState('');
  const record = useMemo(() => {
    try {
      const parsed: unknown = JSON.parse(document);
      return isRecord(parsed) ? parsed : null;
    } catch {
      return null;
    }
  }, [document]);

  if (!record) return <p className="event-edit-form-invalid" role="alert">Corrige el documento en JSON avanzado para abrir el formulario.</p>;

  function update(path: FieldPath, value: unknown) {
    onChange(JSON.stringify(replaceField(record, path, value), null, 2));
  }

  function changePriority(value: string) {
    const code = priorityCodes.get(value);
    const next: AuditDocument = { ...record, event_priority: value };
    if (code && typeof readField(record, 'event_priority_code') === 'string') next.event_priority_code = code;
    onChange(JSON.stringify(next, null, 2));
  }

  const operation = readField(record, 'event_message');
  const editableOperation = operation === undefined || operation === null || isEditableRecord(operation);
  const priority = readField(record, 'event_priority');
  const priorityText = typeof priority === 'string' ? priority : '';
  const channelFields = [
    ...collectChannelFields(readField(operation, 'channel_payload_header'), ['event_message', 'channel_payload_header'], ['Cabecera']),
    ...collectChannelFields(readField(operation, 'channel_payload_detail'), ['event_message', 'channel_payload_detail'], ['Detalle']),
  ];
  const arrays = collectArrays(record)
    .sort((left, right) => arrayOrder(left.path) - arrayOrder(right.path))
    .map(array => ({ ...array, key: JSON.stringify(array.path), label: arrayLabel(array.path) }));
  const selectedArray = arrays.find(({ key }) => key === arraySelection) ?? arrays[0];

  return <fieldset className="event-edit-form" disabled={disabled}>
    <legend className="sr-only">Campos del evento</legend>
    <div className="event-edit-toolbar">
      <div className="event-edit-switch" role="group" aria-label="Vista del formulario">
        <button type="button" aria-pressed={view === 'fields'} aria-controls={`${id}-fields`}
          onClick={() => onViewChange('fields')}>
          <Icon name="sliders" /> Datos
        </button>
        <button type="button" aria-pressed={view === 'arrays'} aria-controls={`${id}-arrays`}
          onClick={() => onViewChange('arrays')}>
          <Icon name="table" /> Listas
        </button>
      </div>
      <button type="button" className="button event-edit-advanced" onClick={onShowAdvanced}>
        <Icon name="code" /> JSON avanzado
      </button>
    </div>

    <fieldset className="event-edit-pane" id={`${id}-fields`} hidden={view !== 'fields'} disabled={view !== 'fields'}>
      <legend className="sr-only">Datos del evento</legend>
      <section className="event-edit-section">
        <h3><Icon name="shield" /> Datos del evento</h3>
        <div className="event-edit-grid">
          <label className="event-edit-field">
            <span>UID <small>Obligatorio</small></span>
            <ScalarInput value={readField(record, 'uid')} inputRef={firstFieldRef} required onChange={value => update(['uid'], value)} />
          </label>
          <label className="event-edit-field">
            <span>Prioridad</span>
            {priority === null || priority === undefined || typeof priority === 'string' ? (
              <select aria-label="Prioridad" value={priorityText} onChange={event => changePriority(event.currentTarget.value)}>
                <option value="">Sin prioridad</option>
                {priorityText && !priorities.some(([key]) => key === priorityText) && <option value={priorityText}>{priorityText}</option>}
                {priorities.map(([key, label]) => <option value={key} key={key}>{label}</option>)}
              </select>
            ) : <ScalarInput value={priority} onChange={value => update(['event_priority'], value)} />}
          </label>
          {eventFields.map(([label, field]) => <label className="event-edit-field" key={field}>
            <span>{label}</span>
            <ScalarInput value={readField(record, field)} onChange={value => update([field], value)} />
          </label>)}
        </div>
      </section>
      {editableOperation ? <section className="event-edit-section">
        <h3><Icon name="activity" /> Operación</h3>
        <div className="event-edit-grid">
          {operationFields.map(([label, field]) => <label className="event-edit-field" key={field}>
            <span>{label}</span>
            <ScalarInput value={readField(operation, field)} onChange={value => update(['event_message', field], value)} />
          </label>)}
          <label className="event-edit-field event-edit-field--wide">
            <span>Descripción de la operación</span>
            <ScalarInput value={readField(operation, 'app_operation_description')} multiline
              onChange={value => update(['event_message', 'app_operation_description'], value)} />
          </label>
        </div>
      </section> : <p className="event-edit-form-invalid">El formato de la operación está disponible en JSON avanzado.</p>}
      <section className="event-edit-section">
        <h3><Icon name="calendar" /> Fechas</h3>
        <div className="event-edit-grid">
          <label className="event-edit-field">
            <span>Fecha del evento · Lima</span>
            <DateInput value={readField(record, 'event_timestamp')} onChange={value => update(['event_timestamp'], value)} />
          </label>
          <label className="event-edit-field">
            <span>Fecha del registro · Lima</span>
            <DateInput value={readField(record, 'log_timestamp')} onChange={value => update(['log_timestamp'], value)} />
          </label>
        </div>
      </section>
      {channelFields.length > 0 && <details className="event-edit-channel">
        <summary><Icon name="list" /> Datos del canal <Icon name="chevron" className="event-edit-channel-arrow" /></summary>
        <div className="event-edit-grid">
          {channelFields.map(({ path, label, value }) => <label className="event-edit-field" key={JSON.stringify(path)}>
            <span>{label}</span>
            {bsonDate(value)
              ? <DateInput value={value} onChange={next => update(path, next)} />
              : <ScalarInput value={value} onChange={next => update(path, next)} />}
          </label>)}
        </div>
      </details>}
    </fieldset>

    <fieldset className="event-edit-pane" id={`${id}-arrays`} hidden={view !== 'arrays'} disabled={view !== 'arrays'}>
      <legend className="sr-only">Listas del evento</legend>
      {arrays.length === 0 ? (
        <div className="event-edit-no-lists"><Icon name="table" /><p>Este evento no tiene listas editables.</p></div>
      ) : (
        <div className={`event-edit-lists${arrays.length > 1 ? ' event-edit-lists--multiple' : ''}`}>
          {arrays.length > 1 && <>
            <div className="event-edit-list-nav" role="group" aria-label="Seleccionar lista">
              {arrays.map(({ key, label, rows }, index) => (
                <button key={key} type="button" aria-pressed={key === selectedArray?.key} aria-controls={`${id}-array-${index}`}
                  onClick={event => {
                    if (event.currentTarget.form?.reportValidity() !== false) setArraySelection(key);
                  }}>
                  <Icon name="list" />
                  <span>{label}</span>
                  <small aria-label={`${rows.length} ${rows.length === 1 ? 'fila' : 'filas'}`}>{rows.length}</small>
                </button>
              ))}
            </div>
            <label className="event-edit-list-select event-edit-field">
              <span>Seleccionar lista</span>
              <select value={selectedArray?.key ?? ''} onChange={event => {
                const { value, form } = event.currentTarget;
                if (form?.reportValidity() !== false) setArraySelection(value);
              }}>
                {arrays.map(({ key, label, rows }) => (
                  <option key={key} value={key}>{label} ({rows.length})</option>
                ))}
              </select>
            </label>
          </>}
          <div className="event-edit-list-content">
            {arrays.map(({ key, path, rows, label }, index) => (
              <fieldset className="event-edit-list-pane" key={key} id={`${id}-array-${index}`}
                hidden={key !== selectedArray?.key} disabled={key !== selectedArray?.key} aria-label={label}>
                <EventArrayEditor label={label} rows={rows} onChange={next => update(path, next)} renderCell={renderArrayCell}
                  defaultColumns={path.at(-1) === 'channel_payload_detail' ? channelDetailColumns : undefined} />
              </fieldset>
            ))}
          </div>
        </div>
      )}
    </fieldset>
  </fieldset>;
}
