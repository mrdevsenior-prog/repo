import type { Row, SheetData } from 'write-excel-file/browser';
import type { AuditAnalytics, AuditPage, CountBucket } from '@/features/audit/model/types';

export type AuditExcelSource =
  | { kind: 'page'; data: AuditPage | null }
  | { kind: 'analytics'; data: AuditAnalytics | null }
  | { kind: 'event'; data: Record<string, unknown> | null; uid: string };

interface AuditSheet {
  sheet: string;
  data: SheetData;
  columns: { width: number }[];
  stickyRowsCount: number;
}

const maxCellLength = 32_767;

function sheet(name: string, headers: string[], widths: number[], rows: Row[]): AuditSheet {
  return {
    sheet: name,
    data: [
      headers.map(value => ({ value, fontWeight: 'bold', color: '#FFFFFF', backgroundColor: '#C8102E' })),
      ...rows,
    ],
    columns: widths.map(width => ({ width })),
    stickyRowsCount: 1,
  };
}

function eventsSheet(page: AuditPage): AuditSheet {
  return sheet(
    'Eventos',
    ['UID', 'Fecha (UTC)', 'Usuario / cuenta', 'Aplicación', 'Operación', 'Acción', 'Categoría', 'Prioridad', 'Tipo', 'Descripción'],
    [38, 27, 25, 15, 22, 17, 19, 14, 18, 50],
    page.items.map(event => [
      event.uid,
      event.eventTimestamp,
      event.accountName,
      event.applicationCode,
      event.operationNumber,
      event.action,
      event.category,
      event.priority,
      event.eventType,
      event.description.slice(0, maxCellLength),
    ]),
  );
}

function countSheet(name: string, firstColumn: string, buckets: CountBucket[]): AuditSheet {
  return sheet(name, [firstColumn, 'Eventos'], [29, 15], buckets.map(({ key, count }) => [key, count]));
}

function analyticsSheets(analytics: AuditAnalytics): AuditSheet[] {
  const { summary, rangeStart, rangeEnd, timezone, generatedAt, undated } = analytics;
  return [
    sheet('Resumen', ['Indicador', 'Valor'], [31, 30], [
      ['Eventos', summary.total],
      ['Aplicaciones', summary.applications],
      ['Alta prioridad', summary.highPriority],
      ['Hoy', summary.today],
      ['Sin fecha', undated],
      ['Desde', rangeStart],
      ['Hasta', rangeEnd],
      ['Zona horaria', timezone],
      ['Generado (UTC)', generatedAt],
    ]),
    countSheet('Por día', 'Fecha', analytics.daily),
    countSheet('Por aplicación', 'Aplicación', analytics.applications),
    countSheet('Por prioridad', 'Prioridad', analytics.priorities),
    countSheet('Por acción', 'Acción', analytics.actions),
    countSheet('Por hora', 'Hora', analytics.hours),
  ];
}

function detailSheet(event: Record<string, unknown>): AuditSheet {
  const rows: Row[] = [];
  for (const [field, value] of Object.entries(event)) {
    const cell = value !== null && typeof value === 'object' ? JSON.stringify(value, null, 2) : value;
    if (typeof cell === 'string' && cell.length > maxCellLength) {
      for (let start = 0, part = 1; start < cell.length; start += maxCellLength, part++) {
        rows.push([`${field} (${part})`, cell.slice(start, start + maxCellLength)]);
      }
    } else if (typeof cell === 'number' || typeof cell === 'boolean' || typeof cell === 'string') {
      rows.push([field, cell]);
    } else {
      rows.push([field, 'null']);
    }
  }
  return sheet('Detalle del evento', ['Campo', 'Valor'], [34, 80], rows);
}

export async function downloadAuditExcel(source: AuditExcelSource): Promise<void> {
  if (!source.data) return;
  const { default: writeExcelFile } = await import('write-excel-file/browser');
  switch (source.kind) {
    case 'page':
      await writeExcelFile([eventsSheet(source.data)]).toFile(`audit-eventos-pagina-${source.data.page + 1}.xlsx`);
      break;
    case 'analytics':
      await writeExcelFile(analyticsSheets(source.data)).toFile('audit-dashboard-estadisticas.xlsx');
      break;
    case 'event':
      await writeExcelFile([detailSheet(source.data)]).toFile(`audit-${source.uid.replace(/[^a-zA-Z0-9_-]/g, '_')}.xlsx`);
      break;
  }
}
