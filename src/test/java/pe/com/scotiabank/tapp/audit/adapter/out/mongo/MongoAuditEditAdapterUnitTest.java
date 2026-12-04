package pe.com.scotiabank.tapp.audit.adapter.out.mongo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.stream.Stream;
import org.bson.BsonString;
import org.bson.BsonValue;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.data.mongodb.core.MongoTemplate;
import pe.com.scotiabank.tapp.audit.domain.AuditEditConflictException;
import pe.com.scotiabank.tapp.audit.domain.AuditEventEdit;

@SuppressWarnings({"unchecked", "rawtypes"})
class MongoAuditEditAdapterUnitTest {
  private static final String COLLECTION = "events";
  private static final String REVISION_FIELD = "edit_revision";
  private static final String DESCRIPTION = "descripción";
  private static final String UID = "uid";

  private final MongoTemplate mongo = Mockito.mock(MongoTemplate.class);
  private final MongoCollection<Bson> collection = Mockito.mock(MongoCollection.class);
  private final FindIterable<Bson> find = Mockito.mock(FindIterable.class, Mockito.RETURNS_SELF);
  private final MongoAuditEditAdapter adapter = new MongoAuditEditAdapter(mongo, COLLECTION);

  @BeforeEach
  void stubLookup() {
    Mockito.doReturn(collection).when(mongo).getCollection(COLLECTION);
    Mockito.when(collection.find(any(Bson.class))).thenReturn(find);
  }

  @Test
  void shouldMatchMissingRevision_whenEditingLegacyEvent() {
    stubLegacyUpdate();
    assertThat(adapter.update(UID, completeChange())).as("updated legacy event")
        .isEqualTo(Map.of(REVISION_FIELD, 1L));

    ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
    Mockito.verify(collection).findOneAndUpdate(filter.capture(), any(Bson.class),
        any(FindOneAndUpdateOptions.class));
    assertThat(filter.getValue().toBsonDocument().toJson())
        .as("compare-and-set filter for a document without a revision").contains("$exists");
  }

  @Test
  void shouldSetSupportedFieldsAndIncrementRevision_whenUpdatingAnEvent() {
    stubLegacyUpdate();
    adapter.update(UID, completeChange());

    ArgumentCaptor<Bson> update = ArgumentCaptor.forClass(Bson.class);
    Mockito.verify(collection).findOneAndUpdate(any(Bson.class), update.capture(),
        any(FindOneAndUpdateOptions.class));
    Map<String, BsonValue> fields = update.getValue().toBsonDocument().getDocument("$set");
    assertThat(fields).as("atomic update of only supported fields").hasSize(5)
        .containsEntry("event_message.app_operation_description", new BsonString(DESCRIPTION))
        .containsEntry("event_priority_code", new BsonString("10"));
    assertThat(update.getValue().toBsonDocument().getDocument("$inc")
        .getInt64(REVISION_FIELD).getValue()).as("revision increment").isEqualTo(1L);
  }

  @ParameterizedTest
  @MethodSource("eventsThatCannotBeEdited")
  void shouldRejectBeforeUpdating_whenCurrentEventCannotBeEdited(
      String scenario, Bson current, Class<? extends RuntimeException> failure) {
    AuditEventEdit edit = new AuditEventEdit(1L, null, null, null, DESCRIPTION);
    Mockito.when(find.first()).thenReturn(current);

    assertThatThrownBy(() -> adapter.update(UID, edit)).as(scenario).isInstanceOf(failure);
    Mockito.verify(collection, Mockito.never()).findOneAndUpdate(any(Bson.class), any(Bson.class),
        any(FindOneAndUpdateOptions.class));
  }

  private static Stream<Arguments> eventsThatCannotBeEdited() {
    return Stream.of(
        Arguments.of("event is absent", null, NoSuchElementException.class),
        Arguments.of("revision is not numeric", new Document(REVISION_FIELD, "1"),
            AuditEditConflictException.class),
        Arguments.of("revision is stale", new Document(REVISION_FIELD, 2L),
            AuditEditConflictException.class),
        Arguments.of("event message is not a document",
            new Document(REVISION_FIELD, 1L).append("event_message", 3),
            IllegalArgumentException.class));
  }

  @Test
  void shouldCreateDescription_whenEventMessageIsAbsent() {
    Mockito.when(find.first())
        .thenReturn(new Document("_id", "original").append(REVISION_FIELD, 1L));
    Mockito.when(collection.findOneAndUpdate(any(Bson.class), any(Bson.class),
        any(FindOneAndUpdateOptions.class))).thenReturn(new Document(REVISION_FIELD, 2L));
    AuditEventEdit description = new AuditEventEdit(1L, null, null, null, DESCRIPTION);

    assertThat(adapter.update(UID, description)).as("revision after writing missing description")
        .isEqualTo(Map.of(REVISION_FIELD, 2L));
  }

  @Test
  void shouldReportConflict_whenConcurrentWritePreventsUpdate() {
    Mockito.when(find.first())
        .thenReturn(new Document("_id", "original").append(REVISION_FIELD, 1L));
    Mockito.when(collection.findOneAndUpdate(any(Bson.class), any(Bson.class),
        any(FindOneAndUpdateOptions.class))).thenReturn(null);
    AuditEventEdit account = new AuditEventEdit(1L, "cuenta", null, null, null);

    assertThatThrownBy(() -> adapter.update(UID, account))
        .as("event modified concurrently").isInstanceOf(AuditEditConflictException.class);
  }

  private void stubLegacyUpdate() {
    Mockito.when(find.first()).thenReturn(new Document("_id", "original")
        .append("event_message", new Document("app_code", "TAPP")));
    Mockito.when(collection.findOneAndUpdate(any(Bson.class), any(Bson.class),
        any(FindOneAndUpdateOptions.class))).thenReturn(new Document(REVISION_FIELD, 1L));
  }

  private static AuditEventEdit completeChange() {
    return new AuditEventEdit(0L, "cuenta", "sesión", "MEDIUM", DESCRIPTION);
  }
}
