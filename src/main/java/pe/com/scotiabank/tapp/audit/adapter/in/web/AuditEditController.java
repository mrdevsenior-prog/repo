package pe.com.scotiabank.tapp.audit.adapter.in.web;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import edu.umd.cs.findbugs.annotations.SuppressMatchType;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import pe.com.scotiabank.tapp.audit.application.port.in.EditAuditEventUseCase;
import pe.com.scotiabank.tapp.audit.domain.AuditEditableDocument;
import pe.com.scotiabank.tapp.audit.domain.AuditEventEdit;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import tools.jackson.databind.JsonNode;

@RestController
public class AuditEditController {
  private final EditAuditEventUseCase service;

  @SuppressFBWarnings(
      value = "EI_EXPOSE_REP2",
      matchType = SuppressMatchType.EXACT,
      justification = "The controller delegates to a shared Spring-managed use case.")
  public AuditEditController(EditAuditEventUseCase service) {
    this.service = service;
  }

  @PatchMapping("/api/v1/audit/events/{uid}")
  Mono<Map<String, Object>> edit(@PathVariable String uid, @RequestBody EditRequest request) {
    return Mono.fromCallable(() -> service.edit(uid, request.toEdit()))
        .subscribeOn(Schedulers.boundedElastic());
  }

  @GetMapping("/api/v1/audit/events/{uid}/editable")
  Mono<AuditEditableDocument> editable(@PathVariable String uid) {
    return Mono.fromCallable(() -> service.editable(uid)).subscribeOn(Schedulers.boundedElastic());
  }

  @PutMapping("/api/v1/audit/events/{uid}")
  Mono<Map<String, Object>> replace(@PathVariable String uid, @RequestBody ReplaceRequest request) {
    return Mono.fromCallable(() -> service.replace(uid, request.toDocument()))
        .subscribeOn(Schedulers.boundedElastic());
  }

  record EditRequest(
      JsonNode expectedRevision,
      String accountName,
      String sessionIdentifier,
      String priority,
      String description) {
    AuditEventEdit toEdit() {
      return new AuditEventEdit(
          revision(expectedRevision), accountName, sessionIdentifier, priority, description);
    }
  }

  record ReplaceRequest(JsonNode expectedRevision, String document) {
    AuditEditableDocument toDocument() {
      return new AuditEditableDocument(revision(expectedRevision), document);
    }
  }

  private static long revision(JsonNode expected) {
    if (expected == null || !expected.isIntegralNumber() || !expected.canConvertToLong()) {
      throw new IllegalArgumentException("La revisión del evento debe ser un entero válido.");
    }
    return expected.longValue();
  }
}
