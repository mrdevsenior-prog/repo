import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

export interface AuditEditableDocument {
  expectedRevision: number;
  document: string;
}

@Injectable({ providedIn: 'root' })
export class AuditEditService {
  private readonly http = inject(HttpClient);

  editable(uid: string) {
    return this.http.get<AuditEditableDocument>(`${this.eventPath(uid)}/editable`);
  }

  replace(uid: string, body: AuditEditableDocument) {
    return this.http.put<Record<string, unknown>>(this.eventPath(uid), body);
  }

  private eventPath(uid: string): string {
    return `/api/v1/audit/events/${encodeURIComponent(uid)}`;
  }
}
