package pe.com.scotiabank.tapp.audit.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.Map;
import org.junit.jupiter.api.Test;
import pe.com.scotiabank.tapp.audit.application.port.out.AuditEditPort;
import pe.com.scotiabank.tapp.audit.application.port.out.AuditQueryPort;
import pe.com.scotiabank.tapp.audit.domain.AuditEventEdit;

class QueryConfigurationUnitTest {
  @Test
  void wiresTheAuditEditPort() {
    AuditEditPort port = mock(AuditEditPort.class);
    AuditEventEdit changes = new AuditEventEdit(0L, "demo", null, null, null);
    Map<String, Object> result = Map.of("uid", "demo");
    when(port.update("demo", changes)).thenReturn(result);
    assertEquals(result, new AuditEditConfiguration().auditEditService(port).edit("demo", changes));
  }

  @Test
  void createsTheConfiguredTimezoneAndWiresTheQueryPort() {
    QueryConfiguration configuration = new QueryConfiguration();
    assertEquals(ZoneId.of("America/Lima"), configuration.auditClock("America/Lima").getZone());
    assertThrows(DateTimeException.class, () -> configuration.auditClock("invalid/timezone"));
    AuditQueryPort port = mock(AuditQueryPort.class);
    configuration.auditQueryService(port).checkConnection();
    verify(port).checkConnection();
  }
}
