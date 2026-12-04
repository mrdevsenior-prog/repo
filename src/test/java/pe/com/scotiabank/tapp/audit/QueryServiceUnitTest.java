package pe.com.scotiabank.tapp.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import pe.com.scotiabank.tapp.audit.application.port.out.AuditQueryPort;
import pe.com.scotiabank.tapp.audit.application.service.AuditQueryService;
import pe.com.scotiabank.tapp.audit.domain.AuditAnalytics;
import pe.com.scotiabank.tapp.audit.domain.AuditCatalogs;
import pe.com.scotiabank.tapp.audit.domain.AuditPage;
import pe.com.scotiabank.tapp.audit.domain.AuditSearch;
import pe.com.scotiabank.tapp.audit.domain.AuditSummary;

class QueryServiceUnitTest {
  private static final String APPLICATION = "TAPP";
  private final AuditQueryPort port = mock(AuditQueryPort.class);
  private final AuditQueryService service = new AuditQueryService(port);
  private final AuditSearch search =
      new AuditSearch("", "", "", null, null, 0, 10, "timestamp", "desc");

  @Test
  void shouldReturnOriginalPage_whenQueryPortFindsEvents() {
    AuditPage page = new AuditPage(List.of(), 12, 0, 10);
    Mockito.when(port.search(search)).thenReturn(page);
    assertThat(service.search(search)).as("The port's page").isSameAs(page);
  }

  @Test
  void shouldReturnOriginalSummary_whenQueryPortSummarizesEvents() {
    AuditSummary summary = new AuditSummary(12, 2, 3, 4);
    Mockito.when(port.summarize(search)).thenReturn(summary);
    assertThat(service.summarize(search)).as("The port's summary").isSameAs(summary);
  }

  @Test
  void shouldReturnOriginalAnalytics_whenQueryPortAggregatesEvents() {
    AuditAnalytics analytics =
        new AuditAnalytics(
            new AuditSummary(12, 2, 3, 4),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            0,
            "2026-11-01",
            "2026-11-13",
            "America/Lima",
            java.time.Instant.EPOCH);
    Mockito.when(port.analytics(search)).thenReturn(analytics);
    assertThat(service.analytics(search)).as("The port's analytics").isSameAs(analytics);
  }

  @Test
  void shouldReturnOriginalCatalogs_whenQueryPortProvidesCatalogs() {
    AuditCatalogs catalogs = new AuditCatalogs(List.of(APPLICATION), List.of("HIGH"));
    Mockito.when(port.catalogs()).thenReturn(catalogs);
    assertThat(service.catalogs()).as("The port's catalogs").isSameAs(catalogs);
  }

  @Test
  void shouldDelegateConnectionCheck_whenServiceHealthIsRequested() {
    service.checkConnection();
    Mockito.verify(port).checkConnection();
  }

  @Test
  void shouldReturnOriginalDocumentOrReportMissing_whenUidIsLookedUp() {
    Map<String, Object> document = Map.of("uid", "uid-1", "items", List.of(1, 2));
    Mockito.when(port.findByUid("uid-1")).thenReturn(Optional.of(document));
    Mockito.when(port.findByUid("missing")).thenReturn(Optional.empty());
    assertThat(service.detail("uid-1")).as("The full port document").isSameAs(document);
    assertThrows(NoSuchElementException.class, () -> service.detail("missing"));
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" ", "\t"})
  void shouldRejectWithoutAccessingMongo_whenUidIsBlank(String uid) {
    assertThrows(IllegalArgumentException.class, () -> service.detail(uid));
    Mockito.verifyNoInteractions(port);
  }

  @Test
  void shouldEnforceUidLength_whenLookingUpAnEvent() {
    assertThrows(IllegalArgumentException.class, () -> service.detail("u".repeat(201)));
    Mockito.when(port.findByUid("u".repeat(200))).thenReturn(Optional.empty());
    assertThrows(NoSuchElementException.class, () -> service.detail("u".repeat(200)));
  }

  @Test
  void shouldPropagateOriginalFailure_whenQueryPortIsUnavailable() {
    IllegalStateException failure = new IllegalStateException("offline");
    Mockito.when(port.search(search)).thenThrow(failure);
    assertThat(assertThrows(IllegalStateException.class, () -> service.search(search)))
        .as("The storage failure")
        .isSameAs(failure);
  }

  @Test
  void shouldRetainCatalogValues_whenInputListIsCleared() {
    List<String> values = new ArrayList<>(List.of(APPLICATION));
    AuditCatalogs catalogs = new AuditCatalogs(values, values);
    values.clear();
    assertEquals(List.of(APPLICATION), catalogs.applications(), "Application catalog copy");
    assertEquals(List.of(APPLICATION), catalogs.priorities(), "Priority catalog copy");
  }

  @Test
  void shouldRetainImmutableBuckets_whenInputOrResultListIsChanged() {
    List<AuditAnalytics.Bucket> buckets =
        new ArrayList<>(List.of(new AuditAnalytics.Bucket("day", 1)));
    final AuditAnalytics analytics =
        new AuditAnalytics(
            new AuditSummary(1, 1, 0, 0),
            buckets,
            buckets,
            buckets,
            buckets,
            buckets,
            0,
            "start",
            "end",
            "America/Lima",
            java.time.Instant.EPOCH);
    buckets.clear();
    for (List<AuditAnalytics.Bucket> list :
        List.of(
            analytics.daily(),
            analytics.applications(),
            analytics.priorities(),
            analytics.actions(),
            analytics.hours())) {
      assertEquals(1, list.size(), "Each analytics list must copy its input");
      assertThrows(UnsupportedOperationException.class, list::clear);
    }
  }
}
