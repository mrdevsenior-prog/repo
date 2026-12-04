package pe.com.scotiabank.tapp.audit.adapter.in.web.error;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.NoSuchElementException;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import pe.com.scotiabank.tapp.audit.adapter.common.error.ApiError;

class QueryExceptionHandlerUnitTest {
  private final QueryExceptionHandler handler = new QueryExceptionHandler();

  @Test
  void shouldRespondBadRequest_whenFilterValueIsInvalid() {
    ResponseEntity<ApiError> response =
        handler.invalid(new IllegalArgumentException("Página inválida"));
    assertEquals(400, response.getStatusCode().value(), "Invalid filter status");
    assertEquals("INVALID_FILTER", response.getBody().code(), "Invalid filter error code");
    assertEquals("Página inválida", response.getBody().message(), "Invalid filter message");
  }

  @Test
  void shouldRespondBadRequest_whenFilterTypeIsInvalid() {
    ResponseEntity<ApiError> response = handler.invalidType();
    assertEquals(400, response.getStatusCode().value(), "Invalid filter type status");
    assertEquals("INVALID_FILTER", response.getBody().code(), "Invalid filter type error code");
  }

  @Test
  void shouldRespondNotFound_whenEventIsMissing() {
    ResponseEntity<ApiError> response =
        handler.missing(new NoSuchElementException("No encontrado"));
    assertEquals(404, response.getStatusCode().value(), "Missing audit event status");
    assertEquals("EVENT_NOT_FOUND", response.getBody().code(), "Missing audit event error code");
  }

  @Test
  void shouldReturnSanitizedError_whenDatabaseIsUnavailable() {
    ResponseEntity<ApiError> response = handler.unavailable();
    assertEquals(503, response.getStatusCode().value(), "Unavailable database status");
    assertEquals(
        "DATABASE_UNAVAILABLE", response.getBody().code(), "Unavailable database error code");
    assertFalse(
        response.getBody().message().contains("mongodb://"), "The database URI must stay private");
  }
}
