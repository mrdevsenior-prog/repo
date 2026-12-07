package pe.com.scotiabank.tapp.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@SpringBootTest(
    classes = AuditApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties =
        "spring.autoconfigure.exclude="
            + "org.springframework.boot.mongodb.autoconfigure.MongoAutoConfiguration,"
            + "org.springframework.boot.data.mongodb.autoconfigure.DataMongoAutoConfiguration")
@MockitoBean(types = MongoTemplate.class)
class AuditSubmissionIntegrationTest {
  private static final String PATH = "/api/v1/audit/security/log";
  private static final String LOCAL_HTTP = "http://localhost:";
  private static final String SUCCESS = "{\"data\":[{\"status\":\"OK\"}]}";
  private static final String PRIVATE_INPUT = "private-input";
  private static final String PRIVATE_PROVIDER_ERROR = "private-provider-error";
  private static final String EVENT_MESSAGE = "event_message";
  private static final String PAYLOAD_DETAIL = "channel_payload_detail";
  private static final Map<String, String> HEADERS =
      Map.of(
          "x-api-version",
          "v1",
          "x-channel-id",
          "WEB",
          "x-originating-appl-code",
          "TAPP",
          "x-country-code",
          "PE");
  private static final AtomicReference<Reply> REPLY = new AtomicReference<>();
  private static final AtomicReference<Recorded> RECORDED = new AtomicReference<>();
  private static final AtomicInteger CALLS = new AtomicInteger();
  private static final HttpServer UPSTREAM = upstream();
  private static final String FIXTURE = fixture();
  private final HttpClient client =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
  @Autowired Environment environment;
  @Autowired JsonMapper mapper;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    registry.add(
        "audit.api.url", () -> LOCAL_HTTP + UPSTREAM.getAddress().getPort() + PATH);
    registry.add("audit.api.connect-timeout", () -> "500ms");
    registry.add("audit.api.read-timeout", () -> "700ms");
  }

  @BeforeEach
  void reset() {
    REPLY.set(new Reply(200, SUCCESS));
    RECORDED.set(null);
    CALLS.set(0);
  }

  @AfterAll
  static void stop() {
    UPSTREAM.stop(0);
  }

  @Test
  void shouldPreserveProducerResponse_whenValidAuditIsSubmitted()
      throws IOException, InterruptedException {
    HttpResponse<String> response = post(FIXTURE, HEADERS);
    assertEquals(200, response.statusCode(), "Valid audit submissions should return HTTP 200");
    assertEquals(
        mapper.readTree(SUCCESS),
        mapper.readTree(response.body()),
        "The producer response body should be returned to the caller");
    assertEquals(1, CALLS.get(), "An accepted submission should call the producer once");
  }

  @Test
  void shouldForwardPostAndHeaders_whenValidAuditIsSubmitted()
      throws IOException, InterruptedException {
    post(FIXTURE, HEADERS);
    Recorded request = RECORDED.get();
    assertNotNull(request, "The producer should receive the forwarded request");
    assertEquals(
        "POST " + PATH,
        request.method() + " " + request.path(),
        "The producer should receive a POST on the audit route");
    assertEquals(HEADERS, request.headers(), "All four audit headers should be forwarded");
  }

  @Test
  void shouldForwardCompletePayload_whenValidAuditIsSubmitted()
      throws IOException, InterruptedException {
    post(FIXTURE, HEADERS);
    Recorded request = RECORDED.get();
    assertNotNull(request, "The producer should receive the audit payload");
    assertEquals(
        mapper.readTree(FIXTURE),
        mapper.readTree(request.body()),
        "The forwarded body should match the original audit document");
    assertEquals(
        20,
        mapper.readTree(request.body()).path(EVENT_MESSAGE).path(PAYLOAD_DETAIL).size(),
        "All 20 payload details should be forwarded");
  }

  @Test
  void shouldPreserveDynamicData_whenPayloadContainsNestedValues()
      throws IOException, InterruptedException {
    ObjectNode body = (ObjectNode) mapper.readTree(FIXTURE);
    ObjectNode header = (ObjectNode) body.path(EVENT_MESSAGE).path("channel_payload_header");
    header.putNull("nullable");
    header.set(
        "nested", mapper.readTree("{\"items\":[{\"amount\":0,\"enabled\":false},null,\"\"]}"));
    body.put("event_timestamp", "2026-11-13T11:00:00.123-05:00");
    assertEquals(
        200,
        post(mapper.writeValueAsString(body), HEADERS).statusCode(),
        "A valid submission with nested dynamic data should be accepted");
    assertEquals(
        body,
        mapper.readTree(RECORDED.get().body()),
        "Nested lists, nulls, and timestamp offsets should be preserved");
  }

  @ParameterizedTest
  @ValueSource(ints = {201, 202})
  void shouldPreserveHttpStatus_whenProducerReturnsSuccess(int status)
      throws IOException, InterruptedException {
    REPLY.set(new Reply(status, SUCCESS));
    assertEquals(
        status,
        post(FIXTURE, HEADERS).statusCode(),
        "The producer success status should be preserved");
  }

  @ParameterizedTest
  @MethodSource("invalidHeaders")
  void shouldRejectRequest_whenRequiredHeaderIsMissingOrBlank(String name, String value)
      throws IOException, InterruptedException {
    Map<String, String> headers = new HashMap<>(HEADERS);
    if (value == null) {
      headers.remove(name);
    } else {
      headers.put(name, value);
    }
    assertEquals(
        400, post(FIXTURE, headers).statusCode(), "An invalid header should return HTTP 400");
    assertEquals(0, CALLS.get(), "An invalid header should prevent any producer call");
  }

  static Stream<Arguments> invalidHeaders() {
    return HEADERS.keySet().stream()
        .flatMap(name -> Stream.of(Arguments.of(name, null), Arguments.of(name, " ")));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"missing", "unknown", "invalid-date", "without-zone", "empty-detail", "malformed"})
  void shouldRejectAndRedactRequest_whenPayloadIsInvalid(String kind)
      throws IOException, InterruptedException {
    ObjectNode body = (ObjectNode) mapper.readTree(FIXTURE);
    switch (kind) {
      case "missing" -> body.remove("account_name");
      case "unknown" -> body.put("unexpected", PRIVATE_INPUT);
      case "invalid-date" -> body.put("event_timestamp", PRIVATE_INPUT);
      case "without-zone" -> body.put("event_timestamp", "2026-11-13T11:00:00");
      case "empty-detail" ->
          ((ObjectNode) body.path(EVENT_MESSAGE).path(PAYLOAD_DETAIL).get(0)).put("key", "");
      default -> {
        // El caso malformed se construye después del switch.
      }
    }
    String json = "malformed".equals(kind) ? "{" + PRIVATE_INPUT : mapper.writeValueAsString(body);
    HttpResponse<String> response = post(json, HEADERS);
    assertEquals(400, response.statusCode(), "Invalid audit payloads should return HTTP 400");
    assertFalse(
        response.body().contains(PRIVATE_INPUT), "The response should redact private input");
    assertEquals(0, CALLS.get(), "An invalid audit payload should prevent any producer call");
  }

  @ParameterizedTest
  @MethodSource("producerRejectionStatuses")
  void shouldMapHttpStatusWithoutRetrying_whenProducerRejectsRequest(int upstreamStatus)
      throws IOException, InterruptedException {
    HttpResponse<String> response = postWithProducerRejection(upstreamStatus);
    assertEquals(
        upstreamStatus < 500 ? upstreamStatus : 502,
        response.statusCode(),
        "Producer client errors should be preserved and server errors mapped to HTTP 502");
    assertEquals(
        upstreamStatus,
        mapper.readTree(response.body()).path("upstream_status").asInt(),
        "The error response should identify the original producer status");
    assertEquals(1, CALLS.get(), "A rejected submission should call the producer once");
  }

  @ParameterizedTest
  @MethodSource("producerRejectionStatuses")
  void shouldRedactErrorBody_whenProducerRejectsRequest(int upstreamStatus)
      throws IOException, InterruptedException {
    HttpResponse<String> response = postWithProducerRejection(upstreamStatus);
    assertFalse(
        response.body().contains(PRIVATE_PROVIDER_ERROR),
        "The response should redact the private producer error");
  }

  static IntStream producerRejectionStatuses() {
    return IntStream.of(400, 401, 403, 409, 429, 500, 503);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"", "{}", "{\"data\":[]}", "{\"data\":[{\"status\":\"\"}]}", "invalid-json"})
  void shouldReturnBadGateway_whenSuccessResponseBodyIsInvalid(String body)
      throws IOException, InterruptedException {
    REPLY.set(new Reply(200, body));
    HttpResponse<String> response = post(FIXTURE, HEADERS);
    assertEquals(502, response.statusCode(), "An invalid producer response should return HTTP 502");
    assertEquals(
        200,
        mapper.readTree(response.body()).path("upstream_status").asInt(),
        "The error response should retain the producer's HTTP 200 status");
    assertEquals(1, CALLS.get(), "An invalid producer response should not trigger a retry");
  }

  @Test
  void shouldRejectRedirectWithoutFollowingIt_whenProducerReturnsRedirect()
      throws IOException, InterruptedException {
    REPLY.set(new Reply(HttpStatus.FOUND.value(), SUCCESS));
    assertEquals(502, post(FIXTURE, HEADERS).statusCode(), "A redirect should return HTTP 502");
    assertEquals(1, CALLS.get(), "A producer redirect should not be followed");
  }

  @Test
  void shouldReturnGatewayTimeoutWithoutRetrying_whenProducerDoesNotRespond()
      throws IOException, InterruptedException {
    CompletableFuture<Void> releaseResponse = new CompletableFuture<>();
    REPLY.set(new Reply(200, SUCCESS, releaseResponse.orTimeout(4, TimeUnit.SECONDS)));
    try {
      assertEquals(
          504, post(FIXTURE, HEADERS).statusCode(), "A producer timeout should return HTTP 504");
      assertEquals(1, CALLS.get(), "A timed out producer call should not be retried");
    } finally {
      releaseResponse.complete(null);
    }
  }

  @Test
  void shouldReturnUnavailableWithoutRetrying_whenProducerDisconnects()
      throws IOException, InterruptedException {
    REPLY.set(new Reply(0, ""));
    assertEquals(
        503, post(FIXTURE, HEADERS).statusCode(), "A producer disconnect should return HTTP 503");
    assertEquals(1, CALLS.get(), "A disconnected producer call should not be retried");
  }

  @Test
  void shouldServeAngularShell_whenRootPageIsRequested() throws IOException, InterruptedException {
    HttpResponse<String> response =
        client.send(
            HttpRequest.newBuilder(URI.create(base() + "/")).GET().build(),
            HttpResponse.BodyHandlers.ofString());
    assertEquals(200, response.statusCode(), "The root page should return HTTP 200");
    assertTrue(
        response.body().contains("<app-root>"), "The root page should contain the Angular app");
  }

  private HttpResponse<String> postWithProducerRejection(int status)
      throws IOException, InterruptedException {
    REPLY.set(new Reply(status, "{\"secret\":\"" + PRIVATE_PROVIDER_ERROR + "\"}"));
    return post(FIXTURE, HEADERS);
  }

  private HttpResponse<String> post(String body, Map<String, String> headers)
      throws IOException, InterruptedException {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create(base() + PATH))
            .timeout(Duration.ofSeconds(5))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body));
    headers.forEach(request::header);
    return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private String base() {
    return LOCAL_HTTP + environment.getProperty("local.server.port");
  }

  private static String fixture() {
    try (InputStream stream =
        AuditSubmissionIntegrationTest.class.getResourceAsStream("/audit-request.json")) {
      return new String(Objects.requireNonNull(stream).readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException exception) {
      throw new ExceptionInInitializerError(exception);
    }
  }

  private static HttpServer upstream() {
    try {
      HttpServer server =
          HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      server.createContext(
          PATH,
          exchange -> {
            try (exchange) {
              final Reply reply = REPLY.get();
              Map<String, String> headers = new HashMap<>();
              HEADERS
                  .keySet()
                  .forEach(name -> headers.put(name, exchange.getRequestHeaders().getFirst(name)));
              RECORDED.set(
                  new Recorded(
                      exchange.getRequestMethod(),
                      exchange.getRequestURI().getPath(),
                      headers,
                      new String(
                          exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
              CALLS.incrementAndGet();
              reply.responseReady().join();
              if (reply.status() == 0) {
                return;
              }
              exchange.getResponseHeaders().set("Content-Type", "application/json");
              if (reply.status() == HttpStatus.FOUND.value()) {
                exchange.getResponseHeaders().set("Location", PATH);
              }
              byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
              exchange.sendResponseHeaders(reply.status(), bytes.length == 0 ? -1 : bytes.length);
              if (bytes.length > 0) {
                exchange.getResponseBody().write(bytes);
              }
            }
          });
      server.start();
      return server;
    } catch (IOException exception) {
      throw new ExceptionInInitializerError(exception);
    }
  }

  private record Reply(int status, String body, CompletableFuture<Void> responseReady) {
    private Reply(int status, String body) {
      this(status, body, CompletableFuture.completedFuture(null));
    }
  }

  private record Recorded(String method, String path, Map<String, String> headers, String body) {}
}
