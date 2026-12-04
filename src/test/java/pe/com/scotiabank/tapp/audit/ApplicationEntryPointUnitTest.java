package pe.com.scotiabank.tapp.audit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.mockStatic;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.beans.BeanUtils;
import org.springframework.boot.SpringApplication;

class ApplicationEntryPointUnitTest {
  @Test
  void shouldStartSpringWithProvidedArguments_whenMainIsInvoked() {
    String[] arguments = {"--server.port=0"};
    try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
      assertDoesNotThrow(() -> BeanUtils.instantiateClass(AuditApplication.class));
      spring.verifyNoInteractions();

      AuditApplication.main(arguments);
      spring.verify(() -> SpringApplication.run(AuditApplication.class, arguments));
    }
  }
}
