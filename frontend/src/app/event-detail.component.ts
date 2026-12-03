import { DatePipe, JsonPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  Component, DestroyRef, ElementRef, Injector, afterNextRender, computed, inject, signal, viewChild,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTabsModule } from '@angular/material/tabs';
import { MatTooltipModule } from '@angular/material/tooltip';
import { finalize } from 'rxjs';
import { AuditApiService, downloadJson, errorMessage } from './audit-api.service';
import { AuditEditableDocument, AuditEditService } from './audit-edit.service';
import { AuditExcelButtonComponent } from './audit-excel-button.component';
import { IconComponent } from './icon.component';
import { DocumentTreeComponent } from './document-tree.component';
import { DocumentArrayTableComponent } from './document-array-table.component';

interface DetailList { path: string; label: string; rows: unknown[] }

function isJsonObject(document: string): boolean {
  try {
    const parsed: unknown = JSON.parse(document);
    return parsed !== null && typeof parsed === 'object' && !Array.isArray(parsed);
  } catch {
    return false;
  }
}

@Component({
  selector: 'app-event-detail',
  standalone: true,
  imports: [DatePipe, JsonPipe, ReactiveFormsModule, MatButtonModule, MatDialogModule, MatFormFieldModule,
    MatInputModule, MatProgressBarModule, MatTabsModule, MatTooltipModule, IconComponent, DocumentTreeComponent,
    DocumentArrayTableComponent, AuditExcelButtonComponent],
  templateUrl: './event-detail.component.html',
  styleUrl: './event-detail.component.scss',
})
export class EventDetailComponent {
  readonly uid = signal(inject<{ uid: string }>(MAT_DIALOG_DATA).uid);
  private readonly api = inject(AuditApiService);
  private readonly editor = inject(AuditEditService);
  private readonly dialog = inject<MatDialogRef<EventDetailComponent>>(MatDialogRef);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  private readonly editDocument = viewChild<ElementRef<HTMLTextAreaElement>>('editDocument');
  private readonly editAction = viewChild<ElementRef<HTMLButtonElement>>('editAction');
  readonly event = signal<Record<string, unknown> | null>(null);
  readonly loading = signal(true);
  readonly error = signal('');
  readonly copied = signal(false);
  readonly copyError = signal(false);
  readonly editing = signal(false);
  readonly editorLoading = signal(false);
  readonly saving = signal(false);
  readonly updated = signal(false);
  readonly editError = signal('');
  readonly conflicted = signal(false);
  readonly editStatus = signal('');
  readonly editable = signal<AuditEditableDocument | null>(null);
  readonly documentControl = new FormControl('', { nonNullable: true });
  private readonly draft = toSignal(this.documentControl.valueChanges, { initialValue: '' });
  readonly hasEdits = computed(() => {
    const base = this.editable();
    return base !== null && this.draft() !== base.document;
  });
  readonly lists = computed<DetailList[]>(() => {
    const lists: DetailList[] = [];
    const visit = (node: Record<string, unknown>, prefix: string): void => {
      Object.entries(node).forEach(([key, value]) => {
        const path = prefix ? `${prefix}.${key}` : key;
        if (Array.isArray(value)) {
          lists.push({ path, label: key === 'channel_payload_detail' ? 'Detalle del canal' : key, rows: value });
        } else if (value !== null && typeof value === 'object') {
          visit(value as Record<string, unknown>, path);
        }
      });
    };
    const event = this.event();
    if (event) visit(event, '');
    return lists;
  });

  constructor() { this.load(); }

  load(): void {
    this.loading.set(true);
    this.error.set('');
    this.api.detail(this.uid()).pipe(
      takeUntilDestroyed(this.destroyRef),
      finalize(() => this.loading.set(false)),
    ).subscribe({
      next: event => this.event.set(event),
      error: error => this.error.set(errorMessage(error)),
    });
  }

  startEditing(): void {
    this.editable.set(null);
    this.documentControl.reset('');
    this.editStatus.set('');
    this.conflicted.set(false);
    this.editing.set(true);
    this.loadEditable();
  }

  loadEditable(): void {
    if (this.editorLoading() || this.saving()) return;
    const reloading = this.conflicted();
    this.editorLoading.set(true);
    this.editError.set('');
    this.editor.editable(this.uid()).pipe(
      takeUntilDestroyed(this.destroyRef),
      finalize(() => this.editorLoading.set(false)),
    ).subscribe({
      next: editable => {
        this.editable.set(editable);
        this.documentControl.reset(editable.document);
        this.conflicted.set(false);
        if (reloading) this.editStatus.set('Versión más reciente cargada.');
        afterNextRender(() => this.editDocument()?.nativeElement.focus(), { injector: this.injector });
      },
      error: error => this.editError.set(errorMessage(error)),
    });
  }

  cancelEditing(): void {
    this.editing.set(false);
    this.editError.set('');
    this.editStatus.set('');
    this.focusEditAction();
  }

  save(): void {
    const base = this.editable();
    if (base === null || this.saving() || this.editorLoading() || this.conflicted() || !this.hasEdits()) return;
    const document = this.documentControl.getRawValue();
    if (!isJsonObject(document)) {
      this.editError.set('El documento debe ser un objeto Extended JSON válido.');
      this.editDocument()?.nativeElement.focus();
      return;
    }
    const wasDisabled = this.dialog.disableClose;
    this.dialog.disableClose = true;
    this.saving.set(true);
    this.editError.set('');
    this.editStatus.set('');
    this.editor.replace(this.uid(), { expectedRevision: base.expectedRevision, document }).pipe(
      takeUntilDestroyed(this.destroyRef),
      finalize(() => {
        this.saving.set(false);
        this.dialog.disableClose = wasDisabled;
      }),
    ).subscribe({
      next: event => {
        this.event.set(event);
        const updatedUid = event['uid'];
        if (typeof updatedUid === 'string' && updatedUid !== this.uid()) {
          this.uid.set(updatedUid);
          this.copied.set(false);
          this.copyError.set(false);
        }
        this.updated.set(true);
        this.editing.set(false);
        this.editStatus.set('Cambios guardados.');
        this.focusEditAction();
      },
      error: error => {
        const code = error instanceof HttpErrorResponse ? error.error?.code : undefined;
        const conflict = code === 'EDIT_CONFLICT';
        this.conflicted.set(conflict);
        if (conflict) {
          this.editError.set('Otra edición cambió este evento. Tu borrador sigue disponible.');
        } else if (code === 'DUPLICATE_UID') {
          this.editError.set('Ese UID ya existe. Usa un UID diferente y vuelve a guardar.');
        } else {
          this.editError.set(errorMessage(error));
        }
      },
    });
  }

  private focusEditAction(): void {
    afterNextRender(() => this.editAction()?.nativeElement.focus(), { injector: this.injector });
  }

  value(path: string): unknown {
    return path.split('.').reduce<unknown>((value, key) => value && typeof value === 'object'
      ? (value as Record<string, unknown>)[key] : undefined, this.event());
  }

  text(path: string): string {
    const value = this.value(path);
    return value === undefined || value === null || value === '' ? '—' : String(value);
  }

  dateValue(path: string): string | null {
    const value = this.value(path);
    return typeof value === 'string' && !Number.isNaN(Date.parse(value)) ? value : null;
  }

  async copyUid(): Promise<void> {
    try {
      await navigator.clipboard.writeText(this.uid());
      this.copied.set(true);
      this.copyError.set(false);
    } catch { this.copyError.set(true); }
  }

  download(): void {
    if (this.event()) downloadJson(this.event(), `audit-${this.uid().replace(/[^a-zA-Z0-9_-]/g, '_')}.json`);
  }
}
