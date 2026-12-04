package pe.com.scotiabank.tapp.audit.adapter.in.web.error;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.NoSuchElementException;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import pe.com.scotiabank.tapp.audit.adapter.common.error.ApiError;
import pe.com.scotiabank.tapp.audit.domain.AuditEditConflictException;

class AuditEditExceptionHandlerUnitTest {
  private final AuditEditExceptionHandler handler = new AuditEditExceptionHandler();

  @Test
  void shouldRespondBadRequest_whenEditValueIsInvalid() {
    ResponseEntity<ApiError> response =
        handler.invalid(new IllegalArgumentException("Campo inválido"));
    assertEquals(400, response.getStatusCode().value(), "Invalid edit status");
    assertEquals("INVALID_EDIT", response.getBody().code(), "Invalid edit error code");
    assertEquals("Campo inválido", response.getBody().message(), "Invalid edit message");
  }

  @Test
  void shouldRespondBadRequest_whenRequestBodyIsMalformed() {
    ResponseEntity<ApiError> response = handler.invalidBody();
    assertEquals(400, response.getStatusCode().value(), "Malformed request status");
  }

  @Test
  void shouldRespondNotFound_whenEventIsMissing() {
    ResponseEntity<ApiError> response = handler.missing(new NoSuchElementException("Sin evento"));
    assertEquals(404, response.getStatusCode().value(), "Missing audit event status");
  }

  @Test
  void shouldRespondConflict_whenRevisionDoesNotMatch() {
    ResponseEntity<ApiError> response = handler.conflict(new AuditEditConflictException());
    assertEquals(409, response.getStatusCode().value(), "Concurrent edit status");
    assertEquals("EDIT_CONFLICT", response.getBody().code(), "Concurrent edit error code");
  }

  @Test
  void shouldRespondServiceUnavailable_whenStorageFails() {
    ResponseEntity<ApiError> response = handler.unavailable();
    assertEquals(503, response.getStatusCode().value(), "Unavailable storage status");
  }
}
