package pe.com.scotiabank.tapp.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.type;
import static org.mockito.Mockito.mock;

import jakarta.validation.Validator;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.time.Duration;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import pe.com.scotiabank.tapp.audit.adapter.in.web.dto.AuditLogRequest;
import pe.com.scotiabank.tapp.audit.adapter.in.web.mapper.AuditWebMapper;
import pe.com.scotiabank.tapp.audit.adapter.out.http.AuditApiClient;
import pe.com.scotiabank.tapp.audit.adapter.out.http.config.AuditApiProperties;
import pe.com.scotiabank.tapp.audit.adapter.out.http.mapper.AuditApiMapper;
import pe.com.scotiabank.tapp.audit.application.exception.AuditDeliveryException;
import pe.com.scotiabank.tapp.audit.application.exception.AuditDeliveryException.FailureKind;
import pe.com.scotiabank.tapp.audit.domain.model.AuditContext;
import pe.com.scotiabank.tapp.audit.domain.model.AuditEvent;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import tools.jackson.databind.json.JsonMapper;

class SenderEdgeCasesUnitTest {
  private static final URI URL = URI.create("http://producer.invalid/log");
  private static final String APPLICATION_CODE = "TAPP";
  private static final String COUNTRY_CODE = "PE";
  private static final AuditContext CONTEXT =
      new AuditContext("v1", "WEB", APPLICATION_CODE, COUNTRY_CODE);
  private static final String PRIVATE_PROVIDER_BODY = "private-provider-body";
  private final AuditWebMapper webMapper = Mappers.getMapper(AuditWebMapper.class);

  @Test
  void shouldPreserveRemainingHeaderPositions_whenLeadingHeadersAreAbsent() {
    assertThat(webMapper.toContext(null, null, APPLICATION_CODE, null))
        .as("The application code should occupy its original header position")
        .isEqualTo(new AuditContext(null, null, APPLICATION_CODE, null));
    assertThat(webMapper.toContext(null, null, null, COUNTRY_CODE))
        .as("The country code should occupy its original header position")
        .isEqualTo(new AuditContext(null, null, null, COUNTRY_CODE));
  }

  @Test
  void shouldPreserveStatusAndCause_whenProviderStatusIsUnregistered() throws IOException {
    AuditApiClient client =
        client(
            request ->
                Mono.just(
                    ClientResponse.create(HttpStatusCode.valueOf(599))
                        .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .body(PRIVATE_PROVIDER_BODY)
                        .build()));
    StepVerifier.create(client.send(event(), CONTEXT))
        .expectErrorSatisfies(
            error ->
                assertThat(error)
                    .as("An unregistered provider status should produce a sanitized delivery error")
                    .hasMessageNotContaining(PRIVATE_PROVIDER_BODY)
                    .isInstanceOfSatisfying(
                        AuditDeliveryException.class,
                        failure -> {
                          assertThat(failure)
                              .as("The delivery failure should retain the provider status")
                              .extracting(
                                  AuditDeliveryException::kind,
                                  AuditDeliveryException::providerStatusCode)
                              .containsExactly(FailureKind.PROVIDER_FAILURE, 599);
                          assertThat(failure.getCause())
                              .as("The internal cause should retain the original provider response")
                              .asInstanceOf(type(WebClientResponseException.class))
                              .extracting(
                                  WebClientResponseException::getStatusText,
                                  WebClientResponseException::getResponseBodyAsString)
                              .containsExactly("Upstream HTTP error", PRIVATE_PROVIDER_BODY);
                        }))
        .verify(Duration.ofSeconds(2));
  }

  @Test
  void shouldClassifyTimeout_whenRequestFailureWrapsTimeoutCause() throws IOException {
    for (Throwable cause :
        new Throwable[] {
          new SocketTimeoutException("socket deadline"), new TimeoutException("deadline")
        }) {
      WebClientRequestException requestFailure =
          new WebClientRequestException(cause, HttpMethod.POST, URL, HttpHeaders.EMPTY);
      AuditApiClient client = client(request -> Mono.error(requestFailure));
      StepVerifier.create(client.send(event(), CONTEXT))
          .expectErrorSatisfies(
              error ->
                  assertThat(error)
                      .as("The request failure should be retained when a timeout is detected")
                      .isInstanceOfSatisfying(
                          AuditDeliveryException.class,
                          failure -> {
                            assertThat(failure.getCause())
                                .as("The timeout should retain the exact request failure")
                                .isSameAs(requestFailure);
                            assertThat(failure.kind())
                                .as("A wrapped timeout should be classified as a timeout")
                                .isEqualTo(FailureKind.TIMEOUT);
                          }))
          .verify(Duration.ofSeconds(2));
    }
  }

  private AuditEvent event() throws IOException {
    try (InputStream stream = getClass().getResourceAsStream("/audit-request.json")) {
      return webMapper.toDomain(
          JsonMapper.builder().build().readValue(stream, AuditLogRequest.class));
    }
  }

  private static AuditApiClient client(ExchangeFunction exchange) {
    return new AuditApiClient(
        WebClient.builder().exchangeFunction(exchange).build(),
        new AuditApiProperties(URL, Duration.ofSeconds(1), Duration.ofSeconds(1)),
        mock(Validator.class),
        Mappers.getMapper(AuditApiMapper.class));
  }
}
