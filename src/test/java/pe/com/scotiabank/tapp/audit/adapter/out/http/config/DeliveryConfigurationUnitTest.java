package pe.com.scotiabank.tapp.audit.adapter.out.http.config;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.reactive.function.client.WebClient;

class DeliveryConfigurationUnitTest {
  private static final URI PRODUCER = URI.create("http://producer.invalid");

  @ParameterizedTest
  @NullSource
  @ValueSource(
      strings = {
        "relative/path",
        "ftp://producer.invalid/log",
        "file:/tmp/log",
        "http:/missing-host"
      })
  void shouldRejectDestination_whenUrlIsMissingOrUnsupported(String url) {
    assertFalse(
        properties(
                url == null ? null : URI.create(url), Duration.ofSeconds(1), Duration.ofSeconds(1))
            .isHttpUrl(),
        "An HTTP destination must specify a host and use HTTP or HTTPS");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "http://producer.invalid/log",
        "https://producer.invalid/log",
        "HTTPS://producer.invalid/log"
      })
  void shouldAcceptDestination_whenUrlIsAbsoluteHttpOrHttps(String url) {
    assertTrue(
        properties(URI.create(url), Duration.ofSeconds(1), Duration.ofSeconds(1)).isHttpUrl(),
        "Absolute HTTP and HTTPS destinations are valid");
  }

  @Test
  void shouldAcceptTimeouts_whenBothArePresentAndPositive() {
    Duration positive = Duration.ofSeconds(1);
    for (Duration invalid : new Duration[] {null, Duration.ZERO, Duration.ofSeconds(-1)}) {
      assertFalse(
          properties(PRODUCER, invalid, positive).isTimeoutsPositive(),
          "A missing or nonpositive connection timeout must be rejected");
      assertFalse(
          properties(PRODUCER, positive, invalid).isTimeoutsPositive(),
          "A missing or nonpositive read timeout must be rejected");
    }
    assertTrue(
        properties(PRODUCER, positive, positive).isTimeoutsPositive(),
        "Positive connection and read timeouts are valid");
  }

  @Test
  void shouldBuildClient_whenConnectionTimeoutIsPositive() {
    AuditClientConfiguration configuration = new AuditClientConfiguration();
    assertNotNull(
        configuration.auditWebClient(
            WebClient.builder(),
            properties(
                PRODUCER,
                Duration.ofNanos(1),
                Duration.ofSeconds(1))),
        "A submillisecond connection timeout must still produce a usable client");
    assertNotNull(
        configuration.auditWebClient(
            WebClient.builder(),
            properties(
                PRODUCER,
                Duration.ofSeconds(3),
                Duration.ofSeconds(10))),
        "A connection timeout of several seconds must produce a usable client");
  }

  private static AuditApiProperties properties(URI url, Duration connect, Duration read) {
    return new AuditApiProperties(url, connect, read);
  }
}
