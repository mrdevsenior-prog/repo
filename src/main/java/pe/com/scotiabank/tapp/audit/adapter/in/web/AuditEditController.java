package pe.com.scotiabank.tapp.audit.adapter.in.web;

import java.util.Map;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import pe.com.scotiabank.tapp.audit.application.port.in.EditAuditEventUseCase;
import pe.com.scotiabank.tapp.audit.domain.AuditEventEdit;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import tools.jackson.databind.JsonNode;

@RestController
public class AuditEditController {
  private final EditAuditEventUseCase service;

  public AuditEditController(EditAuditEventUseCase service) {
    this.service = service;
  }

  @PatchMapping("/api/v1/audit/events/{uid}")
  Mono<Map<String, Object>> edit(@PathVariable String uid, @RequestBody EditRequest request) {
    return Mono.fromCallable(() -> service.edit(uid, request.toEdit()))
        .subscribeOn(Schedulers.boundedElastic());
  }

  record EditRequest(
      JsonNode expectedRevision,
      String accountName,
      String sessionIdentifier,
      String priority,
      String description) {
    AuditEventEdit toEdit() {
      if (expectedRevision == null
          || !expectedRevision.isIntegralNumber()
          || !expectedRevision.canConvertToLong()) {
        throw new IllegalArgumentException("La revisión del evento debe ser un entero válido.");
      }
      return new AuditEventEdit(
          expectedRevision.longValue(), accountName, sessionIdentifier, priority, description);
    }
  }
}
