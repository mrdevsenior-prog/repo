package pe.com.scotiabank.tapp.audit.adapter.in.web.error;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.NoSuchElementException;
import org.junit.jupiter.api.Test;
import pe.com.scotiabank.tapp.audit.domain.AuditEditConflictException;

class AuditEditExceptionHandlerUnitTest {
  @Test
  void reportsBadRequestsMissingEventsConflictsAndUnavailableStorage() {
    var handler = new AuditEditExceptionHandler();
    var invalid = handler.invalid(new IllegalArgumentException("Campo inválido"));
    var malformed = handler.invalidBody();
    var missing = handler.missing(new NoSuchElementException("Sin evento"));
    var conflict = handler.conflict(new AuditEditConflictException());
    var unavailable = handler.unavailable();
    assertAll(
        () -> assertEquals(400, invalid.getStatusCode().value()),
        () -> assertEquals("INVALID_EDIT", invalid.getBody().code()),
        () -> assertEquals("Campo inválido", invalid.getBody().message()),
        () -> assertEquals(400, malformed.getStatusCode().value()),
        () -> assertEquals(404, missing.getStatusCode().value()),
        () -> assertEquals(409, conflict.getStatusCode().value()),
        () -> assertEquals("EDIT_CONFLICT", conflict.getBody().code()),
        () -> assertEquals(503, unavailable.getStatusCode().value()));
  }
}
