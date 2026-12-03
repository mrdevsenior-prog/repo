package pe.com.scotiabank.tapp.audit.adapter.in.web.error;

import com.mongodb.MongoException;
import java.util.NoSuchElementException;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ServerWebInputException;
import pe.com.scotiabank.tapp.audit.adapter.common.error.ApiError;
import pe.com.scotiabank.tapp.audit.adapter.in.web.AuditEditController;
import pe.com.scotiabank.tapp.audit.domain.AuditEditConflictException;

@RestControllerAdvice(assignableTypes = AuditEditController.class)
public class AuditEditExceptionHandler {
  @ExceptionHandler(IllegalArgumentException.class)
  ResponseEntity<ApiError> invalid(IllegalArgumentException exception) {
    return ResponseEntity.badRequest().body(new ApiError("INVALID_EDIT", exception.getMessage()));
  }

  @ExceptionHandler(ServerWebInputException.class)
  ResponseEntity<ApiError> invalidBody() {
    return ResponseEntity.badRequest()
        .body(new ApiError("INVALID_EDIT", "Revisa los campos de la edición."));
  }

  @ExceptionHandler(NoSuchElementException.class)
  ResponseEntity<ApiError> missing(NoSuchElementException exception) {
    return ResponseEntity.status(HttpStatus.NOT_FOUND)
        .body(new ApiError("EVENT_NOT_FOUND", exception.getMessage()));
  }

  @ExceptionHandler(AuditEditConflictException.class)
  ResponseEntity<ApiError> conflict(AuditEditConflictException exception) {
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .body(new ApiError(exception.reason().name(), exception.getMessage()));
  }

  @ExceptionHandler({MongoException.class, DataAccessException.class})
  ResponseEntity<ApiError> unavailable() {
    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .body(new ApiError("DATABASE_UNAVAILABLE", "No se pudo guardar el evento en MongoDB."));
  }
}
