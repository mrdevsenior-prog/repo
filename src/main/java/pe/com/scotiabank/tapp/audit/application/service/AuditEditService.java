package pe.com.scotiabank.tapp.audit.application.service;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import edu.umd.cs.findbugs.annotations.SuppressMatchType;
import java.util.Map;
import pe.com.scotiabank.tapp.audit.application.port.in.EditAuditEventUseCase;
import pe.com.scotiabank.tapp.audit.application.port.out.AuditEditPort;
import pe.com.scotiabank.tapp.audit.domain.AuditEditableDocument;
import pe.com.scotiabank.tapp.audit.domain.AuditEventEdit;

public final class AuditEditService implements EditAuditEventUseCase {
  private final AuditEditPort edits;

  @SuppressFBWarnings(
      value = "EI_EXPOSE_REP2",
      matchType = SuppressMatchType.EXACT,
      justification = "The injected edit port owns storage operations and is shared by design.")
  public AuditEditService(AuditEditPort edits) {
    this.edits = edits;
  }

  @Override
  public Map<String, Object> edit(String uid, AuditEventEdit changes) {
    validateUid(uid);
    changes.validate();
    return edits.update(uid, changes);
  }

  @Override
  public AuditEditableDocument editable(String uid) {
    validateUid(uid);
    return edits.editable(uid);
  }

  @Override
  public Map<String, Object> replace(String uid, AuditEditableDocument replacement) {
    validateUid(uid);
    AuditEventEdit.validateRevision(replacement.expectedRevision());
    if (replacement.document() == null || replacement.document().isBlank()) {
      throw new IllegalArgumentException("Ingresa el documento de auditoría en Extended JSON.");
    }
    return edits.replace(uid, replacement);
  }

  private static void validateUid(String uid) {
    if (uid == null || uid.isBlank() || uid.length() > 200) {
      throw new IllegalArgumentException("El identificador del evento no es válido.");
    }
  }
}
