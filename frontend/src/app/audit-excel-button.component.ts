import { Component, input, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { AuditExcelSource, downloadAuditExcel } from './audit-excel';
import { IconComponent } from './icon.component';

@Component({
  selector: 'app-audit-excel-button',
  standalone: true,
  imports: [MatButtonModule, IconComponent],
  template: `
    <button mat-stroked-button type="button" (click)="download()"
      [disabled]="disabled() || exporting() || !source().data" [attr.aria-busy]="exporting()">
      <app-icon name="download" /> {{ exporting() ? 'Generando…' : label() }}
    </button>
    @if (error()) {
      <span class="export-error" role="alert">{{ error() }}</span>
    }
  `,
  styles: `
    :host { display: inline-flex; flex-direction: column; gap: 4px; }
    .export-error { color: var(--mat-sys-error); font-size: 12px; }
  `,
})
export class AuditExcelButtonComponent {
  readonly source = input.required<AuditExcelSource>();
  readonly label = input('Exportar Excel');
  readonly disabled = input(false);
  readonly exporting = signal(false);
  readonly error = signal('');

  async download(): Promise<void> {
    this.error.set('');
    this.exporting.set(true);
    try {
      await downloadAuditExcel(this.source());
    } catch {
      this.error.set('No se pudo generar el archivo Excel. Inténtalo nuevamente.');
    } finally {
      this.exporting.set(false);
    }
  }
}
