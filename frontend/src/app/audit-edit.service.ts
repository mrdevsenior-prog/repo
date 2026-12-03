import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

export type AuditEditPriority = 'LOW' | 'MEDIUM' | 'HIGH';

export interface AuditEventPatch {
  expectedRevision: number;
  accountName?: string;
  sessionIdentifier?: string;
  priority?: AuditEditPriority;
  description?: string;
}

@Injectable({ providedIn: 'root' })
export class AuditEditService {
  private readonly http = inject(HttpClient);

  update(uid: string, patch: AuditEventPatch) {
    return this.http.patch<Record<string, unknown>>(
      `/api/v1/audit/events/${encodeURIComponent(uid)}`, patch,
    );
  }
}
