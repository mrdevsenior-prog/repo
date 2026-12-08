import { useEffect, useId, useRef, useState, type ReactNode } from 'react';
import { Icon } from '@/core/ui/Icon';
import './event-array-editor.css';

interface EventArrayEditorProps {
  label: string;
  rows: unknown[];
  onChange: (rows: unknown[]) => void;
  renderCell: (value: unknown, update: (value: unknown) => void, label: string) => ReactNode;
  defaultColumns?: readonly string[];
}

const bsonKeys = new Set([
  '$binary', '$code', '$date', '$dbPointer', '$maxKey', '$minKey', '$numberDecimal', '$numberDouble',
  '$numberInt', '$numberLong', '$oid', '$regularExpression', '$symbol', '$timestamp', '$undefined', '$uuid',
]);
const numericKeys = ['$numberInt', '$numberLong', '$numberDouble', '$numberDecimal'];
const columnLabels = new Map([['key', 'Clave'], ['value', 'Valor'], ['description', 'Descripción']]);

function isDocument(value: unknown): value is Record<string, unknown> {
  if (value === null || typeof value !== 'object' || Array.isArray(value)) return false;
  const keys = Object.keys(value);
  return !(keys.length === 1 && bsonKeys.has(keys[0])) &&
    !(keys.length === 2 && keys.includes('$code') && keys.includes('$scope'));
}

function blankValue(example: unknown): unknown {
  if (typeof example === 'boolean') return false;
  if (typeof example === 'number') return 0;
  if (Array.isArray(example)) return [];
  if (isDocument(example)) return Object.fromEntries(Object.entries(example).map(([key, value]) => [key, blankValue(value)]));
  if (example && typeof example === 'object') {
    const key = Object.keys(example)[0];
    if (numericKeys.includes(key)) return { [key]: '0' };
    return null;
  }
  return '';
}

export function EventArrayEditor({ label, rows, onChange, renderCell, defaultColumns = [] }: EventArrayEditorProps) {
  const titleId = useId();
  const addButton = useRef<HTMLButtonElement>(null);
  const table = useRef<HTMLTableElement>(null);
  const pendingFocus = useRef<{ key: number | undefined; edit: boolean } | null>(null);
  const [rowIdentity, setRowIdentity] = useState(() => ({ keys: rows.map((_, index) => index), next: rows.length }));

  // A reloaded draft can supply a different number of rows without calling the local row actions.
  const identity = rowIdentity.keys.length === rows.length ? rowIdentity : {
    keys: rows.map((_, index) => rowIdentity.next + index),
    next: rowIdentity.next + rows.length,
  };
  if (identity !== rowIdentity) setRowIdentity(identity);

  useEffect(() => {
    const target = pendingFocus.current;
    if (!target) return;
    pendingFocus.current = null;

    const row = table.current?.querySelector(`:scope > tbody > tr[data-row-key="${target.key}"]`);
    const cell = target.edit ? row?.querySelector<HTMLElement>('input:enabled, select:enabled, textarea:enabled, summary') : null;
    const remove = row?.querySelector<HTMLButtonElement>(':scope > .event-array-actions > button');
    (cell ?? remove ?? addButton.current)?.focus();
  }, [identity.keys]);

  const documents = rows.filter(isDocument);
  const keys = [...new Set(documents.flatMap(row => Object.keys(row)))];
  const columns = keys.length || (rows.length > 0 && !documents.length) ? keys : defaultColumns;
  const hasValueColumn = rows.length > documents.length || !columns.length;

  function changeRow(index: number, value: unknown) {
    onChange(rows.map((row, position) => position === index ? value : row));
  }

  function addRow() {
    const row = columns.length || documents.length ? Object.fromEntries(columns.map(key => {
      const example = documents.find(document => Object.hasOwn(document, key));
      return [key, blankValue(example?.[key])];
    })) : blankValue(rows.find(value => value !== null));
    pendingFocus.current = { key: identity.next, edit: true };
    setRowIdentity({ keys: [...identity.keys, identity.next], next: identity.next + 1 });
    onChange([...rows, row]);
  }

  function removeRow(index: number) {
    pendingFocus.current = { key: identity.keys[index + 1] ?? identity.keys[index - 1], edit: false };
    setRowIdentity({ keys: identity.keys.filter((_, position) => position !== index), next: identity.next });
    onChange(rows.filter((_, position) => position !== index));
  }

  return (
    <section className="event-array-editor" aria-labelledby={titleId}>
      <header className="event-array-header">
        <div className="event-array-heading">
          <span className="event-array-symbol"><Icon name="table" /></span>
          <div>
            <h3 id={titleId}>{label}</h3>
            <p className="event-array-count" role="status">{rows.length} {rows.length === 1 ? 'fila' : 'filas'}</p>
          </div>
        </div>
        <button ref={addButton} className="button event-array-add" type="button" onClick={addRow}>
          <Icon name="plus" /> Agregar fila
        </button>
      </header>
      {rows.length === 0 ? <p className="event-array-empty"><Icon name="list" /> Todavía no hay filas en esta lista.</p> : (
        <div className="event-array-scroll" tabIndex={0} role="region" aria-labelledby={titleId}>
          <table ref={table} className="event-array-table" aria-labelledby={titleId}>
            <thead>
              <tr>
                <th scope="col">Fila</th>
                {columns.map(key => <th scope="col" key={key}>{columnLabels.get(key) ?? key.replaceAll('_', ' ')}</th>)}
                {hasValueColumn && <th scope="col">{columns.length ? 'Elemento' : 'Valor'}</th>}
                <th scope="col">Acciones</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((row, index) => {
                const document = isDocument(row) ? row : null;
                const rowLabel = `fila ${index + 1}`;
                return (
                  <tr key={identity.keys[index]} data-row-key={identity.keys[index]}>
                    <th scope="row">{index + 1}</th>
                    {columns.map(key => (
                      <td key={key} className="event-array-cell">
                        {document ? renderCell(Object.hasOwn(document, key) ? document[key] : undefined,
                          value => changeRow(index, { ...document, [key]: value }), `${columnLabels.get(key) ?? key}, ${rowLabel}`) : '—'}
                      </td>
                    ))}
                    {hasValueColumn && (
                      <td className="event-array-cell">
                        {document ? '—' : renderCell(row, value => changeRow(index, value), `Valor, ${rowLabel}`)}
                      </td>
                    )}
                    <td className="event-array-actions">
                      <button className="icon-button event-array-remove" type="button" aria-label={`Eliminar ${rowLabel}`}
                        title={`Eliminar ${rowLabel}`} onClick={() => removeRow(index)}><Icon name="trash" /></button>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
