package pe.com.scotiabank.tapp.audit;

import static com.tngtech.archunit.core.domain.Dependency.Predicates.dependency;
import static com.tngtech.archunit.core.domain.Dependency.Predicates.dependencyTarget;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.conditions.ArchConditions;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

class HexagonalArchitectureTest {

  private static final String ROOT = "pe.com.scotiabank.tapp.audit";
  private static final String AUDIT_EDIT_SERVICE = ROOT + ".application.service.AuditEditService";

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
  void shouldAllowCoreReactiveStreamsAndAnalysisMetadata_whenCheckingApplicationLayer() {
    DescribedPredicate<Dependency> spotBugsMetadata =
        dependency(AUDIT_EDIT_SERVICE, "edu.umd.cs.findbugs.annotations.SuppressFBWarnings")
            .or(
                dependency(
                    AUDIT_EDIT_SERVICE, "edu.umd.cs.findbugs.annotations.SuppressMatchType"));
    assertProductionArchitecture(
        classes()
            .that()
            .resideInAPackage(ROOT + ".application..")
            .should(
                ArchConditions.onlyHaveDependenciesWhere(
                    dependencyTarget(
                            JavaClass.Predicates.resideInAnyPackage(
                                "java..",
                                ROOT + ".domain..",
                                ROOT + ".application..",
                                "reactor.core.publisher..",
                                "org.reactivestreams.."))
                        .or(spotBugsMetadata))));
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
