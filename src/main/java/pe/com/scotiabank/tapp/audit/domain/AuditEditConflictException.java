package pe.com.scotiabank.tapp.audit.domain;

public final class AuditEditConflictException extends RuntimeException {
  public AuditEditConflictException() {
    super("El evento cambió desde que lo abriste. Actualiza el detalle antes de editarlo.");
  }
}
