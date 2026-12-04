package pe.com.scotiabank.tapp.audit.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.math.BigInteger;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;
import pe.com.scotiabank.tapp.audit.adapter.in.web.AuditEditController.EditRequest;
import pe.com.scotiabank.tapp.audit.adapter.in.web.AuditEditController.ReplaceRequest;
import pe.com.scotiabank.tapp.audit.application.port.out.AuditEditPort;
import pe.com.scotiabank.tapp.audit.application.service.AuditEditService;
import pe.com.scotiabank.tapp.audit.domain.AuditEditableDocument;
import pe.com.scotiabank.tapp.audit.domain.AuditEventEdit;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

class AuditEditControllerUnitTest {
  private static final Duration TIMEOUT = Duration.ofSeconds(2);
  private static final JsonNodeFactory NODES = JsonNodeFactory.instance;
  private static final String UID = "demo";
  private static final String UID_FIELD = "uid";
  private static final String ACCOUNT_NAME = "sample-account";

  private final AuditEditPort edits = mock(AuditEditPort.class);
  private final AuditEditService service = new AuditEditService(edits);
  private final AuditEditController controller = new AuditEditController(service);

  @Test
  void shouldReturnUpdatedDetail_whenSuppliedFieldsAreEdited() {
    AuditEventEdit changes = new AuditEventEdit(0L, "nueva.cuenta", null, "LOW", null);
    Map<String, Object> updated = Map.of(UID_FIELD, UID, "edit_revision", 1);
    Mockito.when(edits.update(UID, changes)).thenReturn(updated);
    EditRequest request = new EditRequest(NODES.numberNode(0), "nueva.cuenta", null, "LOW", null);
    assertThat(controller.edit(UID, request).block(TIMEOUT))
        .as("The edit should update the supplied fields and return the changed detail")
        .isEqualTo(updated);
  }

  @Test
  void shouldLoadCanonicalJsonAndReturnNewDetail_whenDocumentIsReplaced() {
    AuditEditableDocument document = new AuditEditableDocument(2, "{\"uid\":\"demo\"}");
    Map<String, Object> updated = Map.of(UID_FIELD, UID, "edit_revision", 3);
    Mockito.when(edits.editable(UID)).thenReturn(document);
    Mockito.when(edits.replace(UID, document)).thenReturn(updated);
    assertThat(controller.editable(UID).block(TIMEOUT))
        .as("Edit mode should load the canonical JSON and its revision")
        .isEqualTo(document);
    ReplaceRequest request = new ReplaceRequest(NODES.numberNode(2), document.document());
    assertThat(controller.replace(UID, request).block(TIMEOUT))
        .as("The replacement should submit the complete document and return its new detail")
        .isEqualTo(updated);
  }

  @Test
  void shouldRejectReplacement_whenDocumentIsMissingOrBlank() {
    assertThatThrownBy(() -> service.replace(UID, new AuditEditableDocument(0, null)))
        .as("A missing replacement document should be rejected")
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> service.replace(UID, new AuditEditableDocument(0, "  ")))
        .as("A blank replacement document should be rejected")
        .isInstanceOf(IllegalArgumentException.class);
    Mockito.verifyNoInteractions(edits);
  }

  @ParameterizedTest
  @MethodSource("invalidHttpRevisions")
  void shouldRejectEdit_whenRevisionIsMissingOrInvalid(JsonNode invalid) {
    EditRequest request = new EditRequest(invalid, ACCOUNT_NAME, null, null, null);
    assertThatThrownBy(() -> controller.edit(UID, request).block(TIMEOUT))
        .as("The replacement revision must be an integer in range")
        .isInstanceOf(IllegalArgumentException.class);
    Mockito.verifyNoInteractions(edits);
  }

  private static Stream<JsonNode> invalidHttpRevisions() {
    return Stream.of(
        null,
        NODES.numberNode(0.5),
        NODES.numberNode(BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE)));
  }

  @Test
  void shouldRejectEditBeforePersisting_whenUidIsInvalid() {
    AuditEventEdit valid = new AuditEventEdit(0L, ACCOUNT_NAME, null, null, null);
    for (String invalidUid : Arrays.asList(null, " ", "x".repeat(201))) {
      assertThatThrownBy(() -> service.edit(invalidUid, valid))
          .as("An invalid audit UID should be rejected")
          .isInstanceOf(IllegalArgumentException.class);
    }
    Mockito.verifyNoInteractions(edits);
  }

  @Test
  void shouldRejectEditBeforePersisting_whenFieldValueIsInvalid() {
    for (AuditEventEdit invalid :
        List.of(
            new AuditEventEdit(null, ACCOUNT_NAME, null, null, null),
            new AuditEventEdit(-1L, ACCOUNT_NAME, null, null, null),
            new AuditEventEdit(Long.MAX_VALUE, ACCOUNT_NAME, null, null, null),
            new AuditEventEdit(0L, null, null, null, null),
            new AuditEventEdit(0L, "x".repeat(121), null, null, null),
            new AuditEventEdit(0L, null, "x".repeat(121), null, null),
            new AuditEventEdit(0L, null, null, "INVALIDA", null),
            new AuditEventEdit(0L, null, null, null, "x".repeat(501)))) {
      assertThatThrownBy(() -> service.edit(UID, invalid))
          .as("Invalid audit changes should be rejected: %s", invalid)
          .isInstanceOf(IllegalArgumentException.class);
    }
    Mockito.verifyNoInteractions(edits);
  }

  @Test
  void shouldApplyPartialUpdate_whenOnlyOneFieldIsSupplied() {
    Map<String, Object> updated = Map.of(UID_FIELD, UID);
    for (AuditEventEdit edit :
        List.of(
            new AuditEventEdit(0L, "", null, null, null),
            new AuditEventEdit(0L, null, "", null, null),
            new AuditEventEdit(0L, null, null, "HIGH", null),
            new AuditEventEdit(0L, null, null, null, ""))) {
      Mockito.when(edits.update(UID, edit)).thenReturn(updated);
      assertThat(service.edit(UID, edit))
          .as("Single-field edits should succeed, including when text is cleared: %s", edit)
          .isEqualTo(updated);
    }
  }
}
