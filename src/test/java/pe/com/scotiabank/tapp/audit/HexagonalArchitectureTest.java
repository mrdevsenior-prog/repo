package pe.com.scotiabank.tapp.audit;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

class HexagonalArchitectureTest {

  private static final String ROOT = "pe.com.scotiabank.tapp.audit";

  @Test
  void shouldAllowOnlyJavaAndDomainDependencies_whenCheckingDomainLayer() {
    assertProductionArchitecture(
        classes()
            .that()
            .resideInAPackage(ROOT + ".domain..")
            .should()
            .onlyDependOnClassesThat()
            .resideInAnyPackage("java..", ROOT + ".domain.."));
  }

  @Test
  void shouldAllowOnlyCoreAndReactiveStreamsDependencies_whenCheckingApplicationLayer() {
    assertProductionArchitecture(
        classes()
            .that()
            .resideInAPackage(ROOT + ".application..")
            .should()
            .onlyDependOnClassesThat()
            .resideInAnyPackage(
                "java..",
                ROOT + ".domain..",
                ROOT + ".application..",
                "reactor.core.publisher..",
                "org.reactivestreams.."));
  }

  @Test
  void shouldForbidOutboundDependencies_whenCheckingInboundAdapters() {
    assertProductionArchitecture(
        noClasses()
            .that()
            .resideInAPackage(ROOT + ".adapter.in..")
            .should()
            .dependOnClassesThat()
            .resideInAPackage(ROOT + ".adapter.out.."));
  }

  @Test
  void shouldForbidInboundDependencies_whenCheckingOutboundAdapters() {
    assertProductionArchitecture(
        noClasses()
            .that()
            .resideInAPackage(ROOT + ".adapter.out..")
            .should()
            .dependOnClassesThat()
            .resideInAPackage(ROOT + ".adapter.in.."));
  }

  @Test
  void shouldRequireInterfaces_whenCheckingInputAndOutputPorts() {
    assertProductionArchitecture(
        classes()
            .that()
            .resideInAnyPackage(ROOT + ".application.port.in..", ROOT + ".application.port.out..")
            .should()
            .beInterfaces());
  }

  @Test
  void shouldForbidBlockingHttpClientsAndServletStack_whenCheckingProductionDependencies() {
    assertProductionArchitecture(
        noClasses()
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(
                "org.springframework.web.client..",
                "org.springframework.web.servlet..",
                "jakarta.servlet..",
                "java.net.http.."));
  }

  @Test
  void shouldForbidIndefiniteBlocking_whenCheckingProductionCode() {
    assertProductionArchitecture(noClasses().should().callMethod(Mono.class, "block"));
  }

  @Test
  void shouldForbidBlockingWithTimeout_whenCheckingProductionCode() {
    assertProductionArchitecture(
        noClasses().should().callMethod(Mono.class, "block", Duration.class));
  }

  private static void assertProductionArchitecture(ArchRule rule) {
    rule.check(
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(ROOT));
  }

  @Test
  void shouldForbidInboundAndOutboundDependencies_whenCheckingSharedAdapterTypes() {
    assertProductionArchitecture(
        noClasses()
            .that()
            .resideInAPackage(ROOT + ".adapter.common..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(ROOT + ".adapter.in..", ROOT + ".adapter.out.."));
  }
}
