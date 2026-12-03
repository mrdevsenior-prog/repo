package pe.com.scotiabank.tapp.audit.application.service;

import java.util.Map;
import pe.com.scotiabank.tapp.audit.application.port.in.EditAuditEventUseCase;
import pe.com.scotiabank.tapp.audit.application.port.out.AuditEditPort;
import pe.com.scotiabank.tapp.audit.domain.AuditEventEdit;

public final class AuditEditService implements EditAuditEventUseCase {
  private final AuditEditPort edits;

  public AuditEditService(AuditEditPort edits) {
    this.edits = edits;
  }

  @Override
  public Map<String, Object> edit(String uid, AuditEventEdit changes) {
    if (uid == null || uid.isBlank() || uid.length() > 200) {
      throw new IllegalArgumentException("El identificador del evento no es válido.");
    }
    changes.validate();
    return edits.update(uid, changes);
  }
}
