export interface AuditEvent {
  uid: string;
  accountName: string;
  applicationCode: string;
  operationNumber: string;
  action: string;
  category: string;
  priority: string;
  eventType: string;
  eventTimestamp: string | null;
  description: string;
}

export interface AuditPage { items: AuditEvent[]; total: number; page: number; size: number }
export interface AuditSummary { total: number; applications: number; highPriority: number; today: number }
export interface AuditCatalogs { applications: string[]; priorities: string[] }
export interface CountBucket { key: string; count: number }

export interface AuditAnalytics {
  summary: AuditSummary;
  daily: CountBucket[];
  applications: CountBucket[];
  priorities: CountBucket[];
  actions: CountBucket[];
  hours: CountBucket[];
  undated: number;
  rangeStart: string;
  rangeEnd: string;
  timezone: string;
  generatedAt: string;
}

export interface SearchQuery {
  q: string;
  application: string;
  priority: string;
  from: string;
  to: string;
  page: number;
  size: number;
  sort: string;
  direction: 'asc' | 'desc';
}

export interface AuditEditableDocument {
  expectedRevision: number;
  document: string;
}
