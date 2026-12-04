package pe.com.scotiabank.tapp.audit.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import pe.com.scotiabank.tapp.audit.application.port.out.AuditEditPort;
import pe.com.scotiabank.tapp.audit.application.port.out.AuditQueryPort;
import pe.com.scotiabank.tapp.audit.domain.AuditEventEdit;

class QueryConfigurationUnitTest {
  private static final String UID = "demo";

  @Test
  void shouldDelegateEdit_whenEditServiceIsConfigured() {
    AuditEditPort port = mock(AuditEditPort.class);
    AuditEventEdit changes = new AuditEventEdit(0L, UID, null, null, null);
    Map<String, Object> result = Map.of("uid", UID);
    when(port.update(UID, changes)).thenReturn(result);
    assertEquals(
        result,
        new AuditEditConfiguration().auditEditService(port).edit(UID, changes),
        "The configured edit service must return the port result");
  }

  @Test
  void shouldCreateClock_whenTimezoneIsConfigured() {
    QueryConfiguration configuration = new QueryConfiguration();
    assertEquals(
        ZoneId.of("America/Lima"),
        configuration.auditClock("America/Lima").getZone(),
        "The audit clock must use the configured zone");
    assertThrows(DateTimeException.class, () -> configuration.auditClock("invalid/timezone"));
  }

  @Test
  void shouldCheckPortConnection_whenQueryServiceIsConfigured() {
    QueryConfiguration configuration = new QueryConfiguration();
    AuditQueryPort port = mock(AuditQueryPort.class);
    configuration.auditQueryService(port).checkConnection();
    Mockito.verify(port).checkConnection();
  }
}
