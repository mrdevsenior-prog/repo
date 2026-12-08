import { useEffect, useLayoutEffect, useState } from 'react';
import { downloadAuditExcel, type AuditExcelSource } from '../app/audit-excel';

const iconPaths: Record<string, string> = {
  shield: 'M12 3 4 6v6c0 5 8 9 8 9s8-4 8-9V6l-8-3ZM8 12l3 3 5-6',
  search: 'M21 21l-5-5M18 10a8 8 0 1 1-16 0 8 8 0 0 1 16 0',
  list: 'M8 6h13M8 12h13M8 18h13M3 6h.01M3 12h.01M3 18h.01',
  grid: 'M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z',
  chart: 'M3 3v18h18M7 17v-4M12 17V8M17 17V5',
  activity: 'M2 12h4l3-9 6 18 3-9h4',
  database: 'M20 6c0 2-3.6 3-8 3S4 8 4 6s3.6-3 8-3 8 1 8 3ZM4 6v12c0 2 3.6 3 8 3s8-1 8-3V6M4 12c0 2 3.6 3 8 3s8-1 8-3',
  refresh: 'M20 7v5h-5M4 17v-5h5M6.1 6.1A8 8 0 0 1 19 8l1 4M4 12l1 4a8 8 0 0 0 12.9 1.9',
  download: 'M12 3v12m-5-5 5 5 5-5M5 17v4h14v-4',
  arrow: 'M5 12h14m-5-5 5 5-5 5',
  chevron: 'm9 5 7 7-7 7',
  calendar: 'M4 5h16v16H4zM8 3v4M16 3v4M4 10h16M8 14h2M14 14h2M8 17h2',
  filter: 'M4 7h16M7 12h10M10 17h4',
  close: 'm6 6 12 12M6 18 18 6',
  clock: 'M12 8v5l3 2M22 12a10 10 0 1 1-20 0 10 10 0 0 1 20 0',
  alert: 'M12 8v5M12 17h.01M10 3 1 19h22L14 3z',
  copy: 'M9 9h12v12H9zM15 5V3H3v12h2',
  code: 'm8 7-5 5 5 5m8-10 5 5-5 5m-3-14-2 18',
  check: 'm5 12 4 4L19 6',
  file: 'M14 2H4v20h16V8l-6-6ZM14 2v6h6M8 13h8M8 17h6',
  plus: 'M12 5v14M5 12h14',
  trash: 'M3 6h18M8 6V4h8v2m3 0-1 14H6L5 6m5 4v6m4-6v6',
  table: 'M4 5h16v14H4zM4 10h16M4 14h16M10 10v9',
  pencil: 'm14 6 4 4M4 20l4-.7L20 7.3a2.8 2.8 0 0 0-4-4L4.7 15.9 4 20Z',
  sliders: 'M4 7h5m4 0h7M4 17h10m4 0h2M9 4v6m5 4v6',
  moon: 'M20.9 13.35A9 9 0 0 1 10.65 3.1a9 9 0 1 0 10.25 10.25z',
  sun: 'M12 3v2M12 19v2M3 12h2M19 12h2M5.64 5.64l1.42 1.42m9.88 9.88 1.42 1.42m0-12.72-1.42 1.42m-9.88 9.88-1.42 1.42M16 12a4 4 0 1 1-8 0 4 4 0 0 1 8 0Z',
};

export function Icon({ name = 'file', className = '' }: { name?: string; className?: string }) {
  return (
    <svg className={`audit-icon ${className}`} viewBox="0 0 24 24" fill="none" stroke="currentColor"
      strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      <path d={iconPaths[name] ?? iconPaths.file} />
    </svg>
  );
}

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

type AuditTheme = 'light' | 'dark';
const themeStorageKey = 'log-audit-theme';
const darkQuery = '(prefers-color-scheme: dark)';

function savedTheme(): AuditTheme | null {
  try {
    const value = localStorage.getItem(themeStorageKey);
    return value === 'light' || value === 'dark' ? value : null;
  } catch {
    return null;
  }
}

export function useTheme() {
  const [chosenTheme, setChosenTheme] = useState(savedTheme);
  const [systemDark, setSystemDark] = useState(() => matchMedia(darkQuery).matches);
  const mode = chosenTheme ?? (systemDark ? 'dark' : 'light');

  useEffect(() => {
    const preference = matchMedia(darkQuery);
    const handleChange = (event: MediaQueryListEvent) => setSystemDark(event.matches);
    preference.addEventListener('change', handleChange);
    return () => preference.removeEventListener('change', handleChange);
  }, []);

  useLayoutEffect(() => {
    document.documentElement.dataset.auditTheme = mode;
    const themeColor = mode === 'dark' ? '#211e24' : '#ffffff';
    document.querySelector('meta[name="theme-color"]')?.setAttribute('content', themeColor);
  }, [mode]);

  function toggle() {
    const next = mode === 'light' ? 'dark' : 'light';
    setChosenTheme(next);
    try {
      localStorage.setItem(themeStorageKey, next);
    } catch {
      // The selected mode still applies for the current session.
    }
  }

  return { mode, toggle };
}

export function formatDate(value: string | Date | null, options?: Intl.DateTimeFormatOptions): string {
  if (!value) return '';
  const date = new Date(value);
  if (!Number.isFinite(date.getTime())) return '';
  return new Intl.DateTimeFormat('es-PE', { ...options, timeZone: options?.timeZone ?? 'America/Lima' }).format(date);
}
