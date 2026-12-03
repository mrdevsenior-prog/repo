package pe.com.scotiabank.tapp.audit.domain;

public final class AuditEditConflictException extends RuntimeException {
  public enum Reason {
    EDIT_CONFLICT,
    DUPLICATE_UID,
    UID_INDEX_CONFLICT
  }

  private final Reason reason;

  public AuditEditConflictException() {
    this(
        Reason.EDIT_CONFLICT,
        "El evento cambió desde que lo abriste. Actualiza el detalle antes de editarlo.");
  }

  public AuditEditConflictException(Reason reason, String message) {
    super(message);
    this.reason = reason;
  }

  public Reason reason() {
    return reason;
  }
}
