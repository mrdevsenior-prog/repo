package pe.com.scotiabank.tapp.audit.domain;

import java.util.Map;

public record AuditEventEdit(
    Long expectedRevision,
    String accountName,
    String sessionIdentifier,
    String priority,
    String description) {
  private static final Map<String, String> PRIORITY_CODES =
      Map.of("LOW", "00", "MEDIUM", "10", "HIGH", "20");

  public void validate() {
    validateRevision(expectedRevision);
    if (accountName == null && sessionIdentifier == null
        && priority == null && description == null) {
      throw new IllegalArgumentException("Indica al menos un campo para actualizar.");
    }
    validateLength(accountName, 120, "La cuenta");
    validateLength(sessionIdentifier, 120, "El identificador de sesión");
    validateLength(description, 500, "La descripción");
    if (priority != null && !PRIORITY_CODES.containsKey(priority)) {
      throw new IllegalArgumentException("Selecciona una prioridad baja, media o alta.");
    }
  }

  public String priorityCode() {
    return PRIORITY_CODES.get(priority);
  }

  public static void validateRevision(Long revision) {
    if (revision == null || revision < 0 || revision == Long.MAX_VALUE) {
      throw new IllegalArgumentException("La revisión del evento debe ser un entero válido.");
    }
  }

  private static void validateLength(String value, int maximum, String label) {
    if (value != null && value.length() > maximum) {
      throw new IllegalArgumentException(label + " admite hasta " + maximum + " caracteres.");
    }
  }
}
