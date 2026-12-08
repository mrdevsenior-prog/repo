import { useState } from 'react';
import { Icon } from '@/core/ui/Icon';
import { downloadAuditExcel, type AuditExcelSource } from '@/features/audit/lib/exportExcel';

export function ExcelButton({ source, label = 'Exportar Excel', disabled = false }: {
  source: AuditExcelSource;
  label?: string;
  disabled?: boolean;
}) {
  const [exporting, setExporting] = useState(false);
  const [error, setError] = useState('');

  async function download() {
    setError('');
    setExporting(true);
    try {
      await downloadAuditExcel(source);
    } catch {
      setError('No se pudo generar el archivo Excel. Inténtalo nuevamente.');
    } finally {
      setExporting(false);
    }
  }

  return (
    <span className="excel-export">
      <button className="button" type="button" onClick={download}
        disabled={disabled || exporting || !source.data} aria-busy={exporting}>
        <Icon name="download" /> {exporting ? 'Generando…' : label}
      </button>
      {error && <span className="export-error" role="alert">{error}</span>}
    </span>
  );
}
