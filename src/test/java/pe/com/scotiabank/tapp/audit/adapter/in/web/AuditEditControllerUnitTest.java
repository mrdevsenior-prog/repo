package pe.com.scotiabank.tapp.audit.adapter.in.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigInteger;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import pe.com.scotiabank.tapp.audit.application.port.out.AuditEditPort;
import pe.com.scotiabank.tapp.audit.application.service.AuditEditService;
import pe.com.scotiabank.tapp.audit.domain.AuditEditableDocument;
import pe.com.scotiabank.tapp.audit.domain.AuditEventEdit;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

class AuditEditControllerUnitTest {
  private static final Duration TIMEOUT = Duration.ofSeconds(2);
  private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

  private final AuditEditPort edits = mock(AuditEditPort.class);
  private final AuditEditService service = new AuditEditService(edits);
  private final AuditEditController controller = new AuditEditController(service);

  @Test
  void editsOnlyTheFieldsSuppliedAndReturnsTheChangedDetail() {
    AuditEventEdit changes = new AuditEventEdit(0L, "nueva.cuenta", null, "LOW", null);
    Map<String, Object> updated = Map.of("uid", "demo", "edit_revision", 1);
    when(edits.update("demo", changes)).thenReturn(updated);
    var request =
        new AuditEditController.EditRequest(NODES.numberNode(0), "nueva.cuenta", null, "LOW", null);
    assertEquals(updated, controller.edit("demo", request).block(TIMEOUT));
  }

  @Test
  void loadsCanonicalJsonAndSendsTheCompleteReplacement() {
    AuditEditableDocument document = new AuditEditableDocument(2, "{\"uid\":\"demo\"}");
    Map<String, Object> updated = Map.of("uid", "demo", "edit_revision", 3);
    when(edits.editable("demo")).thenReturn(document);
    when(edits.replace("demo", document)).thenReturn(updated);
    assertEquals(document, controller.editable("demo").block(TIMEOUT));
    var request = new AuditEditController.ReplaceRequest(NODES.numberNode(2), document.document());
    assertEquals(updated, controller.replace("demo", request).block(TIMEOUT));
  }

  @Test
  void rejectsMissingAndBlankReplacementDocuments() {
    assertThrows(
        IllegalArgumentException.class,
        () -> service.replace("demo", new AuditEditableDocument(0, null)));
    assertThrows(
        IllegalArgumentException.class,
        () -> service.replace("demo", new AuditEditableDocument(0, "  ")));
    verifyNoInteractions(edits);
  }

  @ParameterizedTest
  @MethodSource("invalidHttpRevisions")
  void rejectsNonIntegralAndMissingRevisions(JsonNode invalid) {
    var request = new AuditEditController.EditRequest(invalid, "demo", null, null, null);
    assertThrows(
        IllegalArgumentException.class, () -> controller.edit("demo", request).block(TIMEOUT));
    verifyNoInteractions(edits);
  }

  private static Stream<JsonNode> invalidHttpRevisions() {
    return Stream.of(
        null,
        NODES.numberNode(0.5),
        NODES.numberNode(BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE)));
  }

  @Test
  void rejectsInvalidUidAndFieldValuesBeforePersisting() {
    var valid = new AuditEventEdit(0L, "demo", null, null, null);
    assertThrows(IllegalArgumentException.class, () -> service.edit(null, valid));
    assertThrows(IllegalArgumentException.class, () -> service.edit(" ", valid));
    assertThrows(IllegalArgumentException.class, () -> service.edit("x".repeat(201), valid));
    for (AuditEventEdit invalid :
        List.of(
            new AuditEventEdit(null, "demo", null, null, null),
            new AuditEventEdit(-1L, "demo", null, null, null),
            new AuditEventEdit(Long.MAX_VALUE, "demo", null, null, null),
            new AuditEventEdit(0L, null, null, null, null),
            new AuditEventEdit(0L, "x".repeat(121), null, null, null),
            new AuditEventEdit(0L, null, "x".repeat(121), null, null),
            new AuditEventEdit(0L, null, null, "INVALIDA", null),
            new AuditEventEdit(0L, null, null, null, "x".repeat(501)))) {
      assertThrows(IllegalArgumentException.class, () -> service.edit("demo", invalid));
    }
    verifyNoInteractions(edits);
  }

  @Test
  void allowsPartialUpdatesAndClearingTextFields() {
    for (AuditEventEdit edit :
        List.of(
            new AuditEventEdit(0L, "", null, null, null),
            new AuditEventEdit(0L, null, "", null, null),
            new AuditEventEdit(0L, null, null, "HIGH", null),
            new AuditEventEdit(0L, null, null, null, ""))) {
      when(edits.update("demo", edit)).thenReturn(Map.of("uid", "demo"));
      assertEquals(Map.of("uid", "demo"), service.edit("demo", edit));
    }
  }
}
