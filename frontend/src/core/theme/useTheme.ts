import { useEffect, useLayoutEffect, useState } from 'react';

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
