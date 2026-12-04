package pe.com.scotiabank.tapp.audit.adapter.in.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.mockito.Mockito;
import org.springframework.http.ResponseEntity;
import pe.com.scotiabank.tapp.audit.adapter.in.web.dto.AuditLogRequest;
import pe.com.scotiabank.tapp.audit.adapter.in.web.dto.AuditLogResponse;
import pe.com.scotiabank.tapp.audit.adapter.in.web.mapper.AuditWebMapper;
import pe.com.scotiabank.tapp.audit.application.model.AuditSubmission;
import pe.com.scotiabank.tapp.audit.application.port.in.SubmitAuditUseCase;
import pe.com.scotiabank.tapp.audit.domain.model.AuditContext;
import pe.com.scotiabank.tapp.audit.domain.model.AuditResult;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import tools.jackson.databind.json.JsonMapper;

class SubmissionControllerUnitTest {
  private final AuditWebMapper mapper = Mappers.getMapper(AuditWebMapper.class);
  private final SubmitAuditUseCase useCase = mock(SubmitAuditUseCase.class);

  @Test
  void shouldDeferCallingUseCase_whenSubmissionIsNotSubscribed() throws IOException {
    AuditLogRequest request = readRequest();
    new AuditSubmissionController(useCase, mapper)
        .send("v1", "WEB", "TAPP", "PE", Mono.just(request));
    Mockito.verifyNoInteractions(useCase);
  }

  @Test
  void shouldPreserveEventContextAndResponse_whenSubmissionIsSubscribed() throws IOException {
    AuditLogRequest request = readRequest();
    AuditContext context = new AuditContext("v1", "WEB", "TAPP", "PE");
    when(useCase.submit(mapper.toDomain(request), context))
        .thenReturn(
            Mono.just(
                new AuditSubmission(
                    new AuditResult(List.of(new AuditResult.AuditStatus("OK"))), 202)));
    Mono<ResponseEntity<AuditLogResponse>> result =
        new AuditSubmissionController(useCase, mapper)
            .send("v1", "WEB", "TAPP", "PE", Mono.just(request));
    ResponseEntity<AuditLogResponse> expected =
        ResponseEntity.accepted()
            .body(new AuditLogResponse(List.of(new AuditLogResponse.AuditStatus("OK"))));
    StepVerifier.create(result)
        .assertNext(
            response -> assertEquals(expected, response, "The provider status and result are kept"))
        .expectComplete()
        .verify(Duration.ofSeconds(2));
    Mockito.verify(useCase).submit(mapper.toDomain(request), context);
  }

  private AuditLogRequest readRequest() throws IOException {
    try (InputStream stream = getClass().getResourceAsStream("/audit-request.json")) {
      return JsonMapper.builder().build().readValue(stream, AuditLogRequest.class);
    }
  }
}
