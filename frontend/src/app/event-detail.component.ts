import { DatePipe, JsonPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  Component, DestroyRef, ElementRef, Injector, afterNextRender, computed, inject, signal, viewChild,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule, ValidatorFn } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { MatTabsModule } from '@angular/material/tabs';
import { MatTooltipModule } from '@angular/material/tooltip';
import { finalize } from 'rxjs';
import { AuditApiService, downloadJson, errorMessage } from './audit-api.service';
import { AuditEditPriority, AuditEditService, AuditEventPatch } from './audit-edit.service';
import { AuditExcelButtonComponent } from './audit-excel-button.component';
import { IconComponent } from './icon.component';
import { DocumentTreeComponent } from './document-tree.component';
import { DocumentArrayTableComponent } from './document-array-table.component';

interface DetailList { path: string; label: string; rows: unknown[] }

function editablePriority(value: unknown): AuditEditPriority | '' {
  return value === 'LOW' || value === 'MEDIUM' || value === 'HIGH' ? value : '';
}

@Component({
  selector: 'app-event-detail',
  standalone: true,
  imports: [DatePipe, JsonPipe, ReactiveFormsModule, MatButtonModule, MatDialogModule, MatFormFieldModule,
    MatInputModule, MatProgressBarModule, MatSelectModule, MatTabsModule, MatTooltipModule, IconComponent, DocumentTreeComponent,
    DocumentArrayTableComponent, AuditExcelButtonComponent],
  templateUrl: './event-detail.component.html',
  styleUrl: './event-detail.component.scss',
})
export class EventDetailComponent {
  readonly data = inject<{ uid: string }>(MAT_DIALOG_DATA);
  private readonly api = inject(AuditApiService);
  private readonly editor = inject(AuditEditService);
  private readonly dialog = inject<MatDialogRef<EventDetailComponent>>(MatDialogRef);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  private readonly editAccount = viewChild<ElementRef<HTMLInputElement>>('editAccount');
  private readonly editAction = viewChild<ElementRef<HTMLButtonElement>>('editAction');
  readonly event = signal<Record<string, unknown> | null>(null);
  readonly loading = signal(true);
  readonly error = signal('');
  readonly copied = signal(false);
  readonly copyError = signal(false);
  readonly editing = signal(false);
  readonly saving = signal(false);
  readonly updated = signal(false);
  readonly editError = signal('');
  readonly conflicted = signal(false);
  readonly editStatus = signal('');
  readonly editForm = new FormGroup({
    accountName: new FormControl('', { nonNullable: true, validators: this.maxEditedLength('account_name', 120) }),
    sessionIdentifier: new FormControl('', { nonNullable: true, validators: this.maxEditedLength('session_identifier', 120) }),
    priority: new FormControl<AuditEditPriority | ''>('', { nonNullable: true }),
    description: new FormControl('', {
      nonNullable: true, validators: this.maxEditedLength('event_message.app_operation_description', 500),
    }),
  });
  private readonly editValues = toSignal(this.editForm.valueChanges, {
    initialValue: this.editForm.getRawValue(),
  });
  readonly hasEdits = computed(() => {
    this.editValues();
    const patch = this.pendingPatch();
    return Object.keys(patch).length > 1;
  });
  readonly legacyPriority = computed(() => !editablePriority(this.value('event_priority')));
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

  load(refreshEdit = false): void {
    if (this.saving()) return;
    this.loading.set(true);
    if (refreshEdit) this.editForm.disable();
    if (!refreshEdit) this.error.set('');
    this.api.detail(this.data.uid).pipe(
      takeUntilDestroyed(this.destroyRef),
      finalize(() => {
        if (refreshEdit) this.editForm.enable();
        this.loading.set(false);
      }),
    ).subscribe({
      next: event => {
        this.event.set(event);
        if (refreshEdit) {
          this.resetEditor();
          this.editStatus.set('Versión más reciente cargada.');
        }
      },
      error: error => {
        if (refreshEdit) this.editError.set(errorMessage(error));
        else this.error.set(errorMessage(error));
      },
    });
  }

  startEditing(): void {
    this.resetEditor();
    this.editing.set(true);
    afterNextRender(() => this.editAccount()?.nativeElement.focus(), { injector: this.injector });
  }

  cancelEditing(): void {
    this.editing.set(false);
    this.editError.set('');
    this.editStatus.set('');
    this.focusEditAction();
  }

  save(): void {
    if (this.saving() || this.loading() || this.conflicted() || !this.hasEdits() || this.editForm.invalid) return;
    const patch = this.pendingPatch();
    const wasDisabled = this.dialog.disableClose;
    this.dialog.disableClose = true;
    this.saving.set(true);
    this.editForm.disable();
    this.editError.set('');
    this.editStatus.set('');
    this.editor.update(this.data.uid, patch).pipe(
      takeUntilDestroyed(this.destroyRef),
      finalize(() => {
        this.editForm.enable();
        this.saving.set(false);
        this.dialog.disableClose = wasDisabled;
      }),
    ).subscribe({
      next: event => {
        this.event.set(event);
        this.updated.set(true);
        this.editing.set(false);
        this.editStatus.set('Cambios guardados.');
        this.focusEditAction();
      },
      error: error => {
        const conflict = error instanceof HttpErrorResponse && error.status === 409;
        this.conflicted.set(conflict);
        this.editError.set(conflict
          ? 'Este evento cambió desde que lo abriste. Carga la versión más reciente para editarlo.'
          : errorMessage(error));
      },
    });
  }

  private resetEditor(): void {
    this.editForm.reset({
      accountName: this.editableText('account_name'),
      sessionIdentifier: this.editableText('session_identifier'),
      priority: editablePriority(this.value('event_priority')),
      description: this.editableText('event_message.app_operation_description'),
    });
    this.editError.set('');
    this.editStatus.set('');
    this.conflicted.set(false);
  }

  private pendingPatch(): AuditEventPatch {
    const revision = this.value('edit_revision');
    const expectedRevision = typeof revision === 'number' && Number.isSafeInteger(revision) && revision >= 0
      ? revision : 0;
    const patch: AuditEventPatch = { expectedRevision };
    const draft = this.editForm.getRawValue();
    if (draft.accountName.trim() !== this.editableText('account_name').trim()) {
      patch.accountName = draft.accountName.trim();
    }
    if (draft.sessionIdentifier.trim() !== this.editableText('session_identifier').trim()) {
      patch.sessionIdentifier = draft.sessionIdentifier.trim();
    }
    if (draft.description.trim() !== this.editableText('event_message.app_operation_description').trim()) {
      patch.description = draft.description.trim();
    }
    if (draft.priority && draft.priority !== this.value('event_priority')) {
      patch.priority = draft.priority;
    }
    return patch;
  }

  private editableText(path: string): string {
    const value = this.value(path);
    return typeof value === 'string' ? value : '';
  }

  private maxEditedLength(path: string, limit: number): ValidatorFn {
    return control => {
      const value = String(control.value).trim();
      return value !== this.editableText(path).trim() && value.length > limit ? { maxlength: true } : null;
    };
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
      await navigator.clipboard.writeText(this.data.uid);
      this.copied.set(true);
      this.copyError.set(false);
    } catch { this.copyError.set(true); }
  }

  download(): void {
    if (this.event()) downloadJson(this.event(), `audit-${this.data.uid.replace(/[^a-zA-Z0-9_-]/g, '_')}.json`);
  }
}
