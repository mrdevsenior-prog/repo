package pe.com.scotiabank.tapp.audit.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import pe.com.scotiabank.tapp.audit.application.port.in.AuditQueryUseCase;
import pe.com.scotiabank.tapp.audit.domain.AuditAnalytics;
import pe.com.scotiabank.tapp.audit.domain.AuditCatalogs;
import pe.com.scotiabank.tapp.audit.domain.AuditPage;
import pe.com.scotiabank.tapp.audit.domain.AuditSearch;
import pe.com.scotiabank.tapp.audit.domain.AuditSummary;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

class QueryControllerUnitTest {
  private static final Duration TIMEOUT = Duration.ofSeconds(2);
  private static final String APPLICATION = "TAPP";
  private static final String SEVERITY = "HIGH";
  private static final AuditSearch METRICS_SEARCH =
      new AuditSearch("q", APPLICATION, SEVERITY, null, null, 0, 10, "timestamp", "desc");
  private final AuditQueryUseCase useCase = mock(AuditQueryUseCase.class);
  private final AuditQueryController controller = new AuditQueryController(useCase);

  @Test
  void shouldForwardSearchFilters_whenRequestIncludesOffsetDates() {
    AuditPage page = new AuditPage(List.of(), 0, 3, 20);
    Mockito.when(useCase.search(ArgumentMatchers.any())).thenReturn(page);
    AuditPage result =
        controller
            .search(
                " uid ",
                APPLICATION,
                SEVERITY,
                "2026-11-13T00:00:00-05:00",
                "2026-11-14T00:00:00-05:00",
                3,
                20,
                "account",
                "asc")
            .block(TIMEOUT);
    assertThat(result).as("The search should return the use case result").isSameAs(page);
    ArgumentCaptor<AuditSearch> query = ArgumentCaptor.forClass(AuditSearch.class);
    Mockito.verify(useCase).search(query.capture());
    assertThat(query.getValue())
        .as("The search should forward every filter and normalize dates to UTC")
        .isEqualTo(
            new AuditSearch(
                "uid",
                APPLICATION,
                SEVERITY,
                Instant.parse("2026-11-13T05:00:00Z"),
                Instant.parse("2026-11-14T05:00:00Z"),
                3,
                20,
                "account",
                "asc"));
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" ", "\t"})
  void shouldSearchWithoutDateRange_whenDatesAreMissingOrBlank(String date) {
    controller.search("", "", "", date, date, 0, 10, "timestamp", "desc").block(TIMEOUT);
    ArgumentCaptor<AuditSearch> query = ArgumentCaptor.forClass(AuditSearch.class);
    Mockito.verify(useCase).search(query.capture());
    assertThat(query.getValue())
        .as("Optional dates should not introduce a default range")
        .extracting(AuditSearch::from, AuditSearch::to)
        .containsExactly(null, null);
  }

  @Test
  void shouldApplySharedFilters_whenSummaryIsRequested() {
    AuditSummary summary = new AuditSummary(1, 1, 0, 0);
    Mockito.when(useCase.summarize(ArgumentMatchers.any())).thenReturn(summary);
    assertThat(controller.summary("q", APPLICATION, SEVERITY, null, null).block(TIMEOUT))
        .as("The summary endpoint should return the use case result")
        .isSameAs(summary);
    Mockito.verify(useCase).summarize(METRICS_SEARCH);
  }

  @Test
  void shouldApplySharedFilters_whenAnalyticsAreRequested() {
    AuditSummary summary = new AuditSummary(1, 1, 0, 0);
    AuditAnalytics analytics =
        new AuditAnalytics(
            summary,
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            0,
            "a",
            "b",
            "America/Lima",
            Instant.EPOCH);
    Mockito.when(useCase.analytics(ArgumentMatchers.any())).thenReturn(analytics);
    assertThat(controller.analytics("q", APPLICATION, SEVERITY, null, null).block(TIMEOUT))
        .as("The analytics endpoint should return the use case result")
        .isSameAs(analytics);
    Mockito.verify(useCase).analytics(METRICS_SEARCH);
  }

  @Test
  void shouldReturnExactAuditDetail_whenUidIsRequested() {
    Map<String, Object> detail = Map.of("uid", "u1");
    Mockito.when(useCase.detail("u1")).thenReturn(detail);
    assertThat(controller.detail("u1").block(TIMEOUT))
        .as("The detail endpoint should return the audit record matching the UID")
        .isSameAs(detail);
  }

  @Test
  void shouldReturnCatalogs_whenCatalogsAreRequested() {
    AuditCatalogs catalogs = new AuditCatalogs(List.of(APPLICATION), List.of(SEVERITY));
    Mockito.when(useCase.catalogs()).thenReturn(catalogs);
    assertThat(controller.catalogs().block(TIMEOUT))
        .as("The catalogs endpoint should return the use case result")
        .isSameAs(catalogs);
  }

  @Test
  void shouldReturnUpStatus_whenConnectionIsHealthy() {
    assertThat(controller.health().block(TIMEOUT))
        .as("The health endpoint should return UP after the connection check succeeds")
        .containsExactlyEntriesOf(Map.of("status", "UP"));
    Mockito.verify(useCase).checkConnection();
  }

  @ParameterizedTest
  @ValueSource(strings = {"invalid", "2026-11-13T00:00:00"})
  void shouldRejectSearchBeforeQuerying_whenDateIsInvalidOrHasNoOffset(String date) {
    assertThatThrownBy(() -> controller.summary("", "", "", date, null).block(TIMEOUT))
        .as("A date without a valid timezone should be rejected")
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("zona horaria");
    Mockito.verifyNoInteractions(useCase);
  }

  @Test
  void shouldRunMongoQueryOutsideEventLoop_whenSubscribedFromNonBlockingScheduler() {
    Mockito.when(useCase.catalogs())
        .thenAnswer(
            invocation -> {
              assertThat(Schedulers.isInNonBlockingThread())
                  .as("Synchronous Mongo queries should run on a blocking-capable scheduler")
                  .isFalse();
              return new AuditCatalogs(List.of(), List.of());
            });
    Mono<AuditCatalogs> result = controller.catalogs();
    Mockito.verifyNoInteractions(useCase);
    StepVerifier.create(result.subscribeOn(Schedulers.parallel()))
        .expectNext(new AuditCatalogs(List.of(), List.of()))
        .verifyComplete();
  }
}
