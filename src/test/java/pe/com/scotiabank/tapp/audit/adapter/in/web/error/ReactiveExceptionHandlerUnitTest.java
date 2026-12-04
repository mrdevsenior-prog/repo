package pe.com.scotiabank.tapp.audit.adapter.in.web.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.support.WebExchangeBindException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.server.MissingRequestValueException;
import org.springframework.web.server.ServerWebInputException;
import pe.com.scotiabank.tapp.audit.application.exception.AuditDeliveryException;
import pe.com.scotiabank.tapp.audit.application.exception.AuditDeliveryException.FailureKind;
import reactor.test.StepVerifier;

class ReactiveExceptionHandlerUnitTest {
  private static final String PUBLIC_MESSAGE = "Mensaje público";
  private static final String PRIVATE_INPUT = "private-input";
  private static final String PRIVATE_PROVIDER_DATA = "private-provider-data";
  private final ApiExceptionHandler handler = new ApiExceptionHandler();

  @ParameterizedTest
  @MethodSource("failures")
  void shouldReturnPublicProblem_whenAuditDeliveryFails(
      FailureKind kind, Integer upstream, int expected) {
    StepVerifier.create(
            handler.handleAuditApi(
                new AuditDeliveryException(
                    kind,
                    PUBLIC_MESSAGE,
                    upstream,
                    new IllegalStateException(PRIVATE_PROVIDER_DATA)),
                exchange()))
        .assertNext(
            response -> {
              assertThat(response.getStatusCode().value())
                  .as("The HTTP status should match the delivery failure")
                  .isEqualTo(expected);
              ProblemDetail body = (ProblemDetail) response.getBody();
              assertThat(body)
                  .as("The problem detail should expose the public message and producer status")
                  .extracting(ProblemDetail::getDetail, ProblemDetail::getProperties)
                  .containsExactly(
                      PUBLIC_MESSAGE,
                      upstream == null ? null : Map.of("upstream_status", upstream));
              assertThat(body.toString())
                  .as("The problem detail should redact private producer data")
                  .doesNotContain(PRIVATE_PROVIDER_DATA);
            })
        .expectComplete()
        .verify(Duration.ofSeconds(2));
  }

  static Stream<Arguments> failures() {
    return Stream.of(
        Arguments.of(FailureKind.REJECTED, 400, 400),
        Arguments.of(FailureKind.REJECTED, null, 502),
        Arguments.of(FailureKind.PROVIDER_FAILURE, 503, 502),
        Arguments.of(FailureKind.INVALID_RESPONSE, 200, 502),
        Arguments.of(FailureKind.UNAVAILABLE, null, 503),
        Arguments.of(FailureKind.TIMEOUT, null, 504));
  }

  @Test
  void shouldExposeFieldAndRedactValue_whenRequestBindingFails() {
    BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "request");
    binding.addError(new FieldError("request", "account_name", PRIVATE_INPUT));
    WebExchangeBindException exception =
        new WebExchangeBindException(mock(MethodParameter.class), binding);
    StepVerifier.create(
            handler.handleWebExchangeBindException(
                exception, HttpHeaders.EMPTY, HttpStatus.BAD_REQUEST, exchange()))
        .assertNext(
            response -> {
              ProblemDetail body = (ProblemDetail) response.getBody();
              assertThat(response.getStatusCode())
                  .as("A field binding failure should return HTTP 400")
                  .isEqualTo(HttpStatus.BAD_REQUEST);
              assertThat(body.getProperties().get("errors").toString())
                  .as("The public errors should identify the rejected field")
                  .contains("account_name");
              assertThat(body.toString())
                  .as("The public problem detail should hide the rejected value")
                  .doesNotContain(PRIVATE_INPUT);
            })
        .verifyComplete();
  }

  @Test
  void shouldIdentifyFailedParameters_whenMethodValidationFails() {
    ParameterErrors fields = mock(ParameterErrors.class);
    when(fields.getFieldErrors())
        .thenReturn(List.of(new FieldError("request", "event_message", PRIVATE_INPUT)));
    ParameterValidationResult named = mock(ParameterValidationResult.class);
    MethodParameter namedParameter = mock(MethodParameter.class);
    when(namedParameter.getParameterName()).thenReturn("apiVersion");
    when(named.getMethodParameter()).thenReturn(namedParameter);
    ParameterValidationResult unnamed = mock(ParameterValidationResult.class);
    when(unnamed.getMethodParameter()).thenReturn(mock(MethodParameter.class));
    HandlerMethodValidationException exception = mock(HandlerMethodValidationException.class);
    when(exception.getParameterValidationResults()).thenReturn(List.of(fields, named, unnamed));
    StepVerifier.create(
            handler.handleHandlerMethodValidationException(
                exception, HttpHeaders.EMPTY, HttpStatus.BAD_REQUEST, exchange()))
        .assertNext(
            response -> {
              ProblemDetail body = (ProblemDetail) response.getBody();
              assertThat(body.getProperties().get("errors").toString())
                  .as("The public errors should name the parameters and omit private input")
                  .contains("event_message", "apiVersion", "header")
                  .doesNotContain(PRIVATE_INPUT);
            })
        .verifyComplete();
  }

  @Test
  void shouldIdentifyHeader_whenRequiredHeaderIsMissing() {
    MissingRequestValueException missing = mock(MissingRequestValueException.class);
    when(missing.getName()).thenReturn("x-channel-id");
    StepVerifier.create(
            handler.handleMissingRequestValueException(
                missing, HttpHeaders.EMPTY, HttpStatus.BAD_REQUEST, exchange()))
        .assertNext(
            response -> {
              assertThat(response.getStatusCode())
                  .as("Missing a required header should return HTTP 400")
                  .isEqualTo(HttpStatus.BAD_REQUEST);
              assertThat(response.getBody().toString())
                  .as("The public problem detail should identify the missing header")
                  .contains("x-channel-id");
            })
        .verifyComplete();
  }

  @Test
  void shouldReturnSanitizedProblem_whenRequestJsonIsMalformed() {
    StepVerifier.create(
            handler.handleServerWebInputException(
                new ServerWebInputException(PRIVATE_INPUT),
                HttpHeaders.EMPTY,
                HttpStatus.BAD_REQUEST,
                exchange()))
        .assertNext(
            response -> {
              assertThat(response.getStatusCode())
                  .as("Malformed JSON should return HTTP 400")
                  .isEqualTo(HttpStatus.BAD_REQUEST);
              assertThat(response.getBody().toString())
                  .as("The public problem detail should hide the rejected JSON input")
                  .doesNotContain(PRIVATE_INPUT);
            })
        .verifyComplete();
  }

  private static MockServerWebExchange exchange() {
    return MockServerWebExchange.from(
        MockServerHttpRequest.post("/api/v1/audit/security/log").build());
  }
}
