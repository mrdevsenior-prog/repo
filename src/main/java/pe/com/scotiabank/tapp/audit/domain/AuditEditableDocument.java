package pe.com.scotiabank.tapp.audit.domain;

/** The BSON document represented as Extended JSON and its optimistic-lock revision. */
public record AuditEditableDocument(long expectedRevision, String document) {}
