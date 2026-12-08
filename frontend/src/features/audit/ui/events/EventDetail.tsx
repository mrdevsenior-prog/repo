import { useEffect, useId, useMemo, useRef, useState, type KeyboardEvent } from 'react';
import { downloadJson } from '@/core/browser/downloadJson';
import { ApiError } from '@/core/http/client';
import { Icon } from '@/core/ui/Icon';
import { api, errorMessage } from '@/features/audit/api/client';
import type { AuditEditableDocument } from '@/features/audit/model/types';
import { ExcelButton } from '../ExcelButton';
import { EventEditForm } from './EventEditForm';
import './detail.css';

interface DetailProps {
  uid: string;
  onClose: (changes?: { updated: boolean; uid: string }) => void;
}

const tabLabels = ['Detalle', 'Documento completo', 'JSON'] as const;
const columnLabels = new Map([['key', 'Campo'], ['value', 'Valor']]);
const detailFields = [
  ['Usuario / cuenta', 'account_name'],
  ['Aplicación', 'event_message.app_code'],
  ['Número de operación', 'event_message.operation_number'],
  ['Prioridad', 'event_priority'],
  ['Fecha del evento · Lima', 'event_timestamp', true],
  ['Fecha del registro · Lima', 'log_timestamp', true],
] as const;

const limaDateTime = new Intl.DateTimeFormat('es-PE', {
  timeZone: 'America/Lima', year: 'numeric', month: '2-digit', day: '2-digit',
  hour: '2-digit', minute: '2-digit', second: '2-digit', fractionalSecondDigits: 3,
  hourCycle: 'h23',
});

interface DetailList { path: string; label: string; rows: unknown[] }
interface DetailColumn { id: string; key: string | null; label: string }

function isRecord(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === 'object' && !Array.isArray(value);
}

function isJsonObject(document: string): boolean {
  try {
    return isRecord(JSON.parse(document));
  } catch {
    return false;
  }
}

function fieldValue(record: Record<string, unknown>, path: string): unknown {
  return path.split('.').reduce<unknown>((value, key) => isRecord(value) ? value[key] : undefined, record);
}

function fieldText(value: unknown): string {
  return value === undefined || value === null || value === '' ? '—' : String(value);
}

function formatDate(value: unknown): string {
  if (typeof value !== 'string' || Number.isNaN(Date.parse(value))) return 'Sin fecha';
  const parts = Object.fromEntries(limaDateTime.formatToParts(new Date(value)).map(part => [part.type, part.value]));
  return `${parts['day']}/${parts['month']}/${parts['year']} ${parts['hour']}:${parts['minute']}:${parts['second']}.${parts['fractionalSecond']}`;
}

function listFields(record: Record<string, unknown>, prefix = ''): DetailList[] {
  const lists: DetailList[] = [];
  for (const [key, value] of Object.entries(record)) {
    const path = prefix ? `${prefix}.${key}` : key;
    if (Array.isArray(value)) {
      lists.push({ path, label: key === 'channel_payload_detail' ? 'Detalle del canal' : key, rows: value });
    } else if (isRecord(value)) {
      lists.push(...listFields(value, path));
    }
  }
  return lists;
}

function displayValue(value: unknown): string {
  if (value === '') return '""';
  return typeof value === 'object' ? JSON.stringify(value, null, 2) : String(value);
}

function arrayCell(row: unknown, key: string | null): string {
  if (key === null) return isRecord(row) && Object.keys(row).length ? '—' : displayValue(row);
  return isRecord(row) && Object.hasOwn(row, key) ? displayValue(row[key]) : '—';
}

function ArrayTable({ rows, label }: { rows: unknown[]; label: string }) {
  if (rows.length === 0) return <p className="detail-empty-list">Esta lista no contiene elementos.</p>;

  const keys = new Set<string>();
  let hasScalar = false;
  for (const row of rows) {
    if (isRecord(row) && Object.keys(row).length) {
      Object.keys(row).forEach(key => keys.add(key));
    } else {
      hasScalar = true;
    }
  }
  const columns: DetailColumn[] = [...keys].map(key => ({ id: `field:${key}`, key, label: columnLabels.get(key) ?? key }));
  if (hasScalar) columns.push({ id: 'item', key: null, label: keys.has('value') ? 'Elemento' : 'Valor' });

  return (
    <div className="detail-table-scroll" tabIndex={0} role="region" aria-label={`Desplazar tabla: ${label}`}>
      <table aria-label={label}>
        <thead>
          <tr>
            <th scope="col">#</th>
            {columns.map(column => <th key={column.id} scope="col">{column.label}</th>)}
          </tr>
        </thead>
        <tbody>
          {rows.map((row, index) => (
            <tr key={index}>
              <td className="detail-table-position">{index + 1}</td>
              {columns.map(column => (
                <td key={column.id}>
                  <span className={column.key === 'key' ? 'detail-table-key' : undefined}>{arrayCell(row, column.key)}</span>
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function DocumentTree({ record, prefix = '' }: { record: Record<string, unknown>; prefix?: string }) {
  return (
    <ul className="detail-document-fields">
      {Object.entries(record).map(([key, value]) => {
        const path = `${prefix}${key}`;
        if (Array.isArray(value)) {
          return (
            <li key={key}>
              <details open>
                <summary title={path}><code>{key}</code><span>Arreglo · {value.length} elementos</span></summary>
                <ArrayTable rows={value} label={path} />
              </details>
            </li>
          );
        }
        if (isRecord(value) && Object.keys(value).length) {
          return (
            <li key={key}>
              <details open>
                <summary title={path}><code>{key}</code><span>Objeto · {Object.keys(value).length} campos</span></summary>
                <DocumentTree record={value} prefix={`${path}.`} />
              </details>
            </li>
          );
        }
        return <li key={key}><div className="detail-document-value"><code title={path}>{key}</code><span>{displayValue(value)}</span></div></li>;
      })}
    </ul>
  );
}

export function EventDetail({ uid: initialUid, onClose }: DetailProps) {
  const id = useId();
  const dialog = useRef<HTMLDialogElement>(null);
  const content = useRef<HTMLDivElement>(null);
  const editForm = useRef<HTMLFormElement>(null);
  const closeButton = useRef<HTMLButtonElement>(null);
  const editButton = useRef<HTMLButtonElement>(null);
  const firstEditField = useRef<HTMLInputElement>(null);
  const textarea = useRef<HTMLTextAreaElement>(null);
  const editRequest = useRef<AbortController | null>(null);
  const focusEditButton = useRef(false);
  const backdropPressed = useRef(false);
  const [uid, setUid] = useState(initialUid);
  const [event, setEvent] = useState<Record<string, unknown> | null>(null);
  const [loading, setLoading] = useState(true);
  const [attempt, setAttempt] = useState(0);
  const [error, setError] = useState('');
  const [copyStatus, setCopyStatus] = useState<'idle' | 'copied' | 'failed'>('idle');
  const [editing, setEditing] = useState(false);
  const [editMode, setEditMode] = useState<'form' | 'json'>('form');
  const [formView, setFormView] = useState<'fields' | 'arrays'>('fields');
  const [editorLoading, setEditorLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [updated, setUpdated] = useState(false);
  const [editError, setEditError] = useState('');
  const [conflicted, setConflicted] = useState(false);
  const [editStatus, setEditStatus] = useState('');
  const [editable, setEditable] = useState<AuditEditableDocument | null>(null);
  const [draft, setDraft] = useState('');
  const [tab, setTab] = useState(0);
  const lists = useMemo(() => event ? listFields(event) : [], [event]);
  const hasEdits = useMemo(() => {
    if (!editable || draft === editable.document) return false;
    try {
      return JSON.stringify(JSON.parse(draft)) !== JSON.stringify(JSON.parse(editable.document));
    } catch {
      return true;
    }
  }, [draft, editable]);

  useEffect(() => {
    const element = dialog.current;
    const trigger = document.activeElement;
    element?.showModal();
    closeButton.current?.focus();
    return () => {
      element?.close();
      if (trigger instanceof HTMLElement && trigger.isConnected) trigger.focus();
      editRequest.current?.abort();
    };
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError('');
    api.detail(initialUid, controller.signal)
      .then(document => { if (!controller.signal.aborted) setEvent(document); })
      .catch(reason => { if (!controller.signal.aborted) setError(errorMessage(reason)); })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [initialUid, attempt]);

  useEffect(() => {
    if (editing && editable && !editorLoading) {
      if (editMode === 'form') firstEditField.current?.focus();
      else textarea.current?.focus();
    }
    if (!editing && focusEditButton.current) {
      focusEditButton.current = false;
      editButton.current?.focus();
    }
  }, [editMode, editing, editable, editorLoading]);

  function close() {
    if (!saving) onClose(updated ? { updated: true, uid } : undefined);
  }

  async function loadEditable(reloading = false) {
    if (editRequest.current) return;
    const controller = new AbortController();
    editRequest.current = controller;
    setEditorLoading(true);
    setEditError('');
    try {
      const next = await api.editable(uid, controller.signal);
      if (controller.signal.aborted) return;
      if (!isJsonObject(next.document)) {
        setEditError('El servidor devolvió un documento inválido. Vuelve a cargarlo.');
        return;
      }
      setEditable(next);
      setDraft(next.document);
      setConflicted(false);
      if (reloading) setEditStatus('Versión más reciente cargada.');
    } catch (reason) {
      if (!controller.signal.aborted) setEditError(errorMessage(reason));
    } finally {
      editRequest.current = null;
      if (!controller.signal.aborted) setEditorLoading(false);
    }
  }

  function startEditing() {
    setEditable(null);
    setDraft('');
    setEditMode('form');
    setFormView('fields');
    setEditStatus('');
    setConflicted(false);
    setEditing(true);
    content.current?.scrollTo({ top: 0 });
    void loadEditable();
  }

  function cancelEditing() {
    focusEditButton.current = true;
    setEditing(false);
    setEditError('');
    setEditStatus('');
  }

  function changeDraft(value: string) {
    setDraft(value);
    if (!conflicted) setEditError('');
  }

  function toggleEditMode() {
    if (editMode === 'json' && !isJsonObject(draft)) {
      setEditError('Corrige el JSON antes de volver al formulario.');
      textarea.current?.focus();
      return;
    }
    if (!conflicted) setEditError('');
    setEditMode(editMode === 'form' ? 'json' : 'form');
    content.current?.scrollTo({ top: 0 });
  }

  function showFormView(view: 'fields' | 'arrays') {
    if (view === formView || (editForm.current && !editForm.current.reportValidity())) return;
    setFormView(view);
    content.current?.scrollTo({ top: 0 });
  }

  async function save() {
    if (!editable || !hasEdits || conflicted || editRequest.current) return;
    if (!isJsonObject(draft)) {
      setEditError('El documento debe ser un objeto Extended JSON válido.');
      textarea.current?.focus();
      return;
    }

    const controller = new AbortController();
    editRequest.current = controller;
    setSaving(true);
    setEditError('');
    setEditStatus('');
    try {
      const saved = await api.replace(uid, { expectedRevision: editable.expectedRevision, document: draft }, controller.signal);
      if (controller.signal.aborted) return;
      setEvent(saved);
      if (typeof saved['uid'] === 'string' && saved['uid'] !== uid) {
        setUid(saved['uid']);
        setCopyStatus('idle');
      }
      setUpdated(true);
      focusEditButton.current = true;
      setEditing(false);
      setEditStatus('Cambios guardados.');
    } catch (reason) {
      if (controller.signal.aborted) return;
      const code = reason instanceof ApiError ? reason.code : undefined;
      if (code === 'EDIT_CONFLICT') {
        setConflicted(true);
        setEditError('Otra edición cambió este evento. Tu borrador sigue disponible.');
      } else if (code === 'DUPLICATE_UID') {
        setEditError('Ese UID ya existe. Usa un UID diferente y vuelve a guardar.');
      } else {
        setEditError(errorMessage(reason));
      }
    } finally {
      editRequest.current = null;
      if (!controller.signal.aborted) setSaving(false);
    }
  }

  async function copyUid() {
    try {
      await navigator.clipboard.writeText(uid);
      setCopyStatus('copied');
    } catch {
      setCopyStatus('failed');
    }
  }

  function onTabKeyDown(key: KeyboardEvent<HTMLButtonElement>) {
    let next: number;
    if (key.key === 'ArrowRight') next = (tab + 1) % tabLabels.length;
    else if (key.key === 'ArrowLeft') next = (tab + tabLabels.length - 1) % tabLabels.length;
    else if (key.key === 'Home') next = 0;
    else if (key.key === 'End') next = tabLabels.length - 1;
    else return;
    key.preventDefault();
    setTab(next);
    document.getElementById(`${id}-tab-${next}`)?.focus();
  }

  const progressLabel = saving ? 'Guardando evento' : editorLoading ? 'Cargando documento editable' : 'Cargando detalle';

  return (
    <dialog
      ref={dialog}
      className="detail-dialog"
      aria-labelledby={`${id}-title`}
      onCancel={event => { event.preventDefault(); close(); }}
      onPointerDown={event => { backdropPressed.current = event.target === event.currentTarget; }}
      onClick={event => { if (backdropPressed.current && event.target === event.currentTarget) close(); }}
    >
      <div className="detail-frame">
        <header className="detail-header">
          <div className="detail-heading">
            <span className="detail-heading-icon"><Icon name={editing ? 'pencil' : 'file'} /></span>
            <div className="detail-heading-text">
              <h2 id={`${id}-title`}>{editing ? 'Editar evento' : 'Detalle del evento'}</h2>
              <div className="detail-uid">
                <code title={uid}>{uid}</code>
                <button className="icon-button detail-copy-button" type="button" title="Copiar identificador" aria-label="Copiar UID" onClick={() => void copyUid()}>
                  <Icon name={copyStatus === 'copied' ? 'check' : 'copy'} />
                </button>
              </div>
            </div>
          </div>
          <button ref={closeButton} className="icon-button detail-close-button" type="button" disabled={saving} aria-label="Cerrar detalle" onClick={close}>
            <Icon name="close" />
          </button>
        </header>
        {copyStatus !== 'idle' && <p className="detail-copy-message" role="status">{copyStatus === 'copied' ? 'Identificador copiado.' : 'No se pudo copiar. Puedes seleccionar el identificador.'}</p>}
        {editStatus && <p className="detail-status" role="status"><Icon name="check" />{editStatus}</p>}
        {(loading || editorLoading || saving) && <div className="detail-progress" role="progressbar" aria-label={progressLabel} />}

        <div className="detail-content" ref={content}>
          {error && <div className="detail-error" role="alert"><Icon name="alert" /><p>{error}</p><button className="button" type="button" onClick={() => setAttempt(value => value + 1)}>Reintentar</button></div>}
          {editing ? (
            <form className="detail-edit" id={`${id}-edit`} ref={editForm}
              onSubmit={event => { event.preventDefault(); void save(); }}
              onInvalid={event => {
                const section = (event.target as HTMLElement).closest('details');
                if (section) section.open = true;
              }}
            >
              {editError && (
                <div className="detail-edit-error" role="alert">
                  <Icon name="alert" />
                  <div>
                    <p>{editError}</p>
                    {(conflicted || !editable) && (
                      <button className="button" type="button" disabled={editorLoading} onClick={() => void loadEditable(conflicted)}>
                        {conflicted ? 'Descartar borrador y recargar' : 'Reintentar carga'}
                      </button>
                    )}
                  </div>
                </div>
              )}
              {editable && <>
                {editMode === 'form' ? (
                  <EventEditForm key={editable.expectedRevision} document={draft} onChange={changeDraft}
                    disabled={saving || editorLoading} firstFieldRef={firstEditField}
                    view={formView} onViewChange={showFormView} onShowAdvanced={toggleEditMode} />
                ) : <>
                  <div className="detail-editor-options">
                    <button className="button" type="button" disabled={saving || editorLoading} onClick={toggleEditMode}>
                      <Icon name="list" /> Volver al formulario
                    </button>
                  </div>
                  <p id={`${id}-help`} className="detail-note">Conserva las etiquetas de Extended JSON, como <code>$date</code>, para mantener los tipos BSON. El servidor gestiona <code>_id</code> y la revisión.</p>
                  <label className="detail-field">
                    <span>Documento completo (Extended JSON)</span>
                    <textarea ref={textarea} className="detail-editor" value={draft}
                      onChange={event => changeDraft(event.target.value)} readOnly={saving || editorLoading}
                      aria-describedby={`${id}-help`} rows={15} spellCheck={false} autoCapitalize="off" autoComplete="off"
                    />
                  </label>
                </>}
              </>}
            </form>
          ) : event && (
            <>
              <div className="detail-tabs" role="tablist" aria-label="Vistas del evento">
                {tabLabels.map((label, index) => (
                  <button key={label} id={`${id}-tab-${index}`} role="tab" type="button"
                    aria-selected={tab === index} aria-controls={`${id}-panel-${index}`} tabIndex={tab === index ? 0 : -1}
                    onClick={() => setTab(index)} onKeyDown={onTabKeyDown}
                  >{label}</button>
                ))}
              </div>
              <div className="detail-tab-content" id={`${id}-panel-0`} role="tabpanel" aria-labelledby={`${id}-tab-0`} tabIndex={0} hidden={tab !== 0}>
                {tab === 0 && <>
                  <p className="detail-operation">{fieldText(fieldValue(event, 'event_message.app_operation_description'))}</p>
                  <div className="detail-fields" aria-label="Datos del evento">
                    {detailFields.map(([label, path, date]) => {
                      const value = fieldValue(event, path);
                      const text = date ? formatDate(value) : fieldText(value);
                      return <label className="detail-field" key={path}><span>{label}</span><input value={text} title={text} readOnly /></label>;
                    })}
                  </div>
                  <div className="detail-session"><span>Sesión</span><code>{fieldText(fieldValue(event, 'session_identifier'))}</code></div>
                  {lists.map(list => <section key={list.path} className="detail-list" aria-label={list.label}>
                    <div className="detail-list-heading"><h3>{list.label}</h3><span>{list.rows.length} {list.rows.length === 1 ? 'registro' : 'registros'}</span></div>
                    {lists.length > 1 && <code className="detail-list-path">{list.path}</code>}
                    <ArrayTable rows={list.rows} label={`${list.label}: ${list.path}`} />
                  </section>)}
                  {lists.length === 0 && <p className="detail-empty-list">Este documento no contiene listas de detalle.</p>}
                </>}
              </div>
              <div className="detail-tab-content" id={`${id}-panel-1`} role="tabpanel" aria-labelledby={`${id}-tab-1`} tabIndex={0} hidden={tab !== 1}>
                {tab === 1 && <><p className="detail-note">Todos los campos de MongoDB. Las listas se presentan en tablas.</p><DocumentTree record={event} /></>}
              </div>
              <div className="detail-tab-content" id={`${id}-panel-2`} role="tabpanel" aria-labelledby={`${id}-tab-2`} tabIndex={0} hidden={tab !== 2}>
                {tab === 2 && <><p className="detail-note">Documento completo. Las fechas y los identificadores se muestran como texto.</p><pre>{JSON.stringify(event, null, 2)}</pre></>}
              </div>
            </>
          )}
        </div>

        <footer className="detail-actions">
          {editing ? <>
            <button className="button" type="button" onClick={cancelEditing} disabled={saving || editorLoading}>
              <Icon name="close" /> Cancelar
            </button>
            <button className="button button--primary" type="submit" form={`${id}-edit`} disabled={saving || editorLoading || conflicted || !hasEdits}>
              <Icon name={saving ? 'refresh' : 'check'} /> {saving ? 'Guardando…' : 'Guardar cambios'}
            </button>
          </> : <>
            <button className="button" type="button" onClick={close}>Cerrar</button>
            <button className="button" type="button" disabled={!event || loading} onClick={() => downloadJson(event, `audit-${uid.replace(/[^a-zA-Z0-9_-]/g, '_')}.json`)}><Icon name="download" /> JSON</button>
            <ExcelButton source={{ kind: 'event', data: event, uid }} label="Excel" disabled={!event || loading} />
            <button ref={editButton} className="button button--primary" type="button" onClick={startEditing} disabled={!event || loading || Boolean(error)}>
              <Icon name="pencil" /> Editar evento
            </button>
          </>}
        </footer>
      </div>
    </dialog>
  );
}
