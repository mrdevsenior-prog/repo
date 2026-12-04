package pe.com.scotiabank.tapp.audit;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication(proxyBeanMethods = false)
@ConfigurationPropertiesScan
public final class AuditApplication {
  private AuditApplication() {}

  public static void main(String[] args) {
    SpringApplication.run(AuditApplication.class, args);
  }
}
