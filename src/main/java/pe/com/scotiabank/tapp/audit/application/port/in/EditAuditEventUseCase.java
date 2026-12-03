package pe.com.scotiabank.tapp.audit.application.port.in;

import java.util.Map;
import pe.com.scotiabank.tapp.audit.domain.AuditEventEdit;

public interface EditAuditEventUseCase {
  Map<String, Object> edit(String uid, AuditEventEdit changes);
}
