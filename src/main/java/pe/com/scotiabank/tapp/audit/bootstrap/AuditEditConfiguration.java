package pe.com.scotiabank.tapp.audit.bootstrap;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import pe.com.scotiabank.tapp.audit.application.port.in.EditAuditEventUseCase;
import pe.com.scotiabank.tapp.audit.application.port.out.AuditEditPort;
import pe.com.scotiabank.tapp.audit.application.service.AuditEditService;

@Configuration
public class AuditEditConfiguration {
  @Bean
  EditAuditEventUseCase auditEditService(AuditEditPort edits) {
    return new AuditEditService(edits);
  }
}
