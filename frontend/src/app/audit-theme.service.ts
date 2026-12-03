import { DOCUMENT } from '@angular/common';
import { DestroyRef, Injectable, inject, signal } from '@angular/core';

type AuditTheme = 'light' | 'dark';
const storageKey = 'log-audit-theme';

@Injectable({ providedIn: 'root' })
export class AuditThemeService {
  private readonly document = inject(DOCUMENT);
  private readonly browser = this.document.defaultView;
  private readonly systemPreference = this.browser?.matchMedia('(prefers-color-scheme: dark)');
  private readonly current = signal<AuditTheme>('light');
  readonly mode = this.current.asReadonly();
  private chosen: AuditTheme | null = this.loadPreference();

  constructor() {
    this.apply(this.chosen ?? this.systemMode());
    const onSystemChange = () => {
      if (!this.chosen) this.apply(this.systemMode());
    };
    this.systemPreference?.addEventListener('change', onSystemChange);
    inject(DestroyRef).onDestroy(() => this.systemPreference?.removeEventListener('change', onSystemChange));
  }

  toggle(): void {
    this.chosen = this.mode() === 'light' ? 'dark' : 'light';
    this.apply(this.chosen);
    try {
      this.browser?.localStorage.setItem(storageKey, this.chosen);
    } catch {
      // The current session still supports toggling when storage is unavailable.
    }
  }

  private loadPreference(): AuditTheme | null {
    try {
      const stored = this.browser?.localStorage.getItem(storageKey);
      return stored === 'light' || stored === 'dark' ? stored : null;
    } catch {
      return null;
    }
  }

  private systemMode(): AuditTheme {
    return this.systemPreference?.matches ? 'dark' : 'light';
  }

  private apply(mode: AuditTheme): void {
    this.current.set(mode);
    this.document.documentElement.dataset['auditTheme'] = mode;
    this.document.querySelector('meta[name="theme-color"]')?.setAttribute('content', mode === 'dark' ? '#211e24' : '#ffffff');
  }
}
