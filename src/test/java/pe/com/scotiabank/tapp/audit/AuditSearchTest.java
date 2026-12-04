package pe.com.scotiabank.tapp.audit;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import pe.com.scotiabank.tapp.audit.domain.AuditSearch;

class AuditSearchTest {
  private static final String SORT_BY_TIMESTAMP = "timestamp";
  private static final String DESCENDING = "desc";
  private static final Instant DAY = Instant.parse("2026-11-13T00:00:00Z");

  @ParameterizedTest
  @CsvSource({"-1,10", "10001,10", "0,0", "0,101"})
  void shouldRejectPagination_whenPageOrSizeIsOutOfRange(int page, int size) {
    assertThrows(
        IllegalArgumentException.class,
        () -> new AuditSearch("", "", "", null, null, page, size, SORT_BY_TIMESTAMP, DESCENDING),
        "Pagination outside the allowed range must be rejected");
  }

  @Test
  void shouldRejectSort_whenFieldOrDirectionIsUnsupported() {
    assertThrows(
        IllegalArgumentException.class,
        () -> new AuditSearch("", "", "", null, null, 0, 10, "$where", DESCENDING),
        "An unsupported sort field must be rejected");
    assertThrows(
        IllegalArgumentException.class,
        () -> new AuditSearch("", "", "", null, null, 0, 10, SORT_BY_TIMESTAMP, "drop"),
        "An unsupported sort direction must be rejected");
  }

  @Test
  void shouldRejectInterval_whenDatesAreEqualOrReversed() {
    assertThrows(
        IllegalArgumentException.class,
        () -> new AuditSearch("", "", "", DAY, DAY, 0, 10, SORT_BY_TIMESTAMP, DESCENDING),
        "Equal start and end dates must be rejected");
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new AuditSearch(
                "", "", "", DAY.plusSeconds(1), DAY, 0, 10, SORT_BY_TIMESTAMP, DESCENDING),
        "A start date after the end date must be rejected");
  }

  @Test
  void shouldNormalizeTextFilters_whenValuesArePaddedOrNull() {
    AuditSearch search =
        new AuditSearch("  persona  ", null, " HIGH ", null, null, 0, 10, SORT_BY_TIMESTAMP,
            DESCENDING);
    assertAll(
        () -> assertEquals("persona", search.q(), "The query must be trimmed"),
        () -> assertEquals("", search.application(), "A missing application must be empty"),
        () -> assertEquals("HIGH", search.priority(), "The priority must be trimmed"));
  }

  @Test
  void shouldRejectTextFilters_whenAnyFilterExceedsItsLimit() {
    assertThrows(
        IllegalArgumentException.class,
        () -> new AuditSearch("x".repeat(121), "", "", null, null, 0, 10, SORT_BY_TIMESTAMP,
            DESCENDING),
        "Queries longer than 120 characters must be rejected");
    assertThrows(
        IllegalArgumentException.class,
        () -> new AuditSearch("", "a".repeat(41), "", null, null, 0, 10, SORT_BY_TIMESTAMP,
            DESCENDING),
        "Applications longer than 40 characters must be rejected");
    assertThrows(
        IllegalArgumentException.class,
        () -> new AuditSearch("", "", "p".repeat(41), null, null, 0, 10, SORT_BY_TIMESTAMP,
            DESCENDING),
        "Priorities longer than 40 characters must be rejected");
  }

  @Test
  void shouldAcceptSearch_whenTextAndPaginationReachTheirLimits() {
    assertDoesNotThrow(
        () ->
            new AuditSearch(
                "q".repeat(120),
                "a".repeat(40),
                "p".repeat(40),
                DAY,
                DAY.plusSeconds(1),
                10_000,
                100,
                "priority",
                "asc"),
        "Values at the upper limits must be accepted");
  }

  @Test
  void shouldAcceptInterval_whenEitherDateIsOmitted() {
    assertDoesNotThrow(
        () -> new AuditSearch(null, null, null, DAY, null, 0, 1, "account", DESCENDING),
        "An interval with only a start date must be accepted");
    assertDoesNotThrow(
        () -> new AuditSearch(null, null, null, null, DAY, 0, 1, "application", DESCENDING),
        "An interval with only an end date must be accepted");
  }
}
