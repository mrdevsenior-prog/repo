package pe.com.scotiabank.tapp.audit.application.port.out;

import java.util.Map;
import pe.com.scotiabank.tapp.audit.domain.AuditEditableDocument;
import pe.com.scotiabank.tapp.audit.domain.AuditEventEdit;

public interface AuditEditPort {
  Map<String, Object> update(String uid, AuditEventEdit changes);

  AuditEditableDocument editable(String uid);

  Map<String, Object> replace(String uid, AuditEditableDocument replacement);
}
