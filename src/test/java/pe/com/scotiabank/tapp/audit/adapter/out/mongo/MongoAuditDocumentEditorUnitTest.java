package pe.com.scotiabank.tapp.audit.adapter.out.mongo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;

import com.mongodb.MongoException;
import com.mongodb.client.FindIterable;
import com.mongodb.client.ListIndexesIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndReplaceOptions;
import com.mongodb.client.model.IndexOptions;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.data.mongodb.core.MongoTemplate;
import pe.com.scotiabank.tapp.audit.domain.AuditEditConflictException;
import pe.com.scotiabank.tapp.audit.domain.AuditEditConflictException.Reason;
import pe.com.scotiabank.tapp.audit.domain.AuditEditableDocument;

@SuppressWarnings({"unchecked", "rawtypes"})
class MongoAuditDocumentEditorUnitTest {
  private static final String ID_FIELD = "_id";
  private static final String UID_FIELD = "uid";
  private static final String REVISION_FIELD = "edit_revision";
  private static final String TIMESTAMP_FIELD = "event_timestamp";
  private static final String COLLECTION = "events";
  private static final String ORIGINAL_UID = "demo";
  private static final String AT = "2026-12-03T11:07:00Z";
  private static final int DUPLICATE_KEY = 11_000;
  private static final ObjectId ID = new ObjectId("000000000000000000000001");

  private final MongoTemplate mongo = Mockito.mock(MongoTemplate.class);
  private final MongoCollection<Bson> collection = Mockito.mock(MongoCollection.class);
  private final FindIterable<Bson> find = Mockito.mock(FindIterable.class, Mockito.RETURNS_SELF);
  private final ListIndexesIterable<Bson> indexes =
      Mockito.mock(ListIndexesIterable.class, Mockito.RETURNS_SELF);
  private final MongoAuditEditAdapter adapter = new MongoAuditEditAdapter(mongo, COLLECTION);

  @BeforeEach
  void stubLookup() {
    Mockito.doReturn(collection).when(mongo).getCollection(COLLECTION);
    Mockito.when(collection.find(any(Bson.class))).thenReturn(find);
  }

  @Test
  void shouldPreserveStoredBsonTypes_whenPreparingEditableCopy() {
    long identifier = 9_007_199_254_740_993L;
    Map<String, Object> event = Document.parse("""
        {"event_timestamp":{"$date":"%s"}}
        """.formatted(AT));
    event.put(ID_FIELD, ID);
    event.put(UID_FIELD, ORIGINAL_UID);
    event.put(REVISION_FIELD, 2L);
    event.put("extended_id", identifier);
    Mockito.when(find.first()).thenReturn(new Document(event));

    AuditEditableDocument editable = adapter.editable(ORIGINAL_UID);
    Map<String, Object> copy = Document.parse(editable.document());

    assertThat(editable.expectedRevision()).as("revision of the stored document").isEqualTo(2);
    assertThat(editable.document()).as("Extended JSON for a BSON int64").contains("$numberLong");
    assertThat(copy).as("editable fields and BSON values")
        .containsEntry("extended_id", identifier)
        .containsEntry(TIMESTAMP_FIELD, event.get(TIMESTAMP_FIELD))
        .doesNotContainKeys(ID_FIELD, REVISION_FIELD);
  }

  @Test
  void shouldKeepIdentityAndIncrementRevision_whenReplacingBusinessFields() {
    Mockito.when(find.first()).thenReturn(new Document(ID_FIELD, ID));
    Mockito.when(collection.findOneAndReplace(any(Bson.class), any(Document.class),
        any(FindOneAndReplaceOptions.class))).thenAnswer(invocation -> invocation.getArgument(1));
    AuditEditableDocument edit =
        new AuditEditableDocument(0, """
            {"uid":"demo","event_message":{"changed":true},
             "event_timestamp":{"$date":"2026-12-03T11:07:00Z"},"added":null}
            """);

    Map<String, Object> changed = adapter.replace(ORIGINAL_UID, edit);

    Mockito.verify(collection).findOneAndReplace(any(Bson.class), any(Document.class),
        any(FindOneAndReplaceOptions.class));
    assertThat(changed).as("preserved MongoDB identity, updated revision and business fields")
        .containsEntry(ID_FIELD, ID.toHexString())
        .containsEntry(REVISION_FIELD, 1L).containsEntry(TIMESTAMP_FIELD, AT)
        .containsKey("added").doesNotContainKey("account_name");
    Mockito.verify(collection, Mockito.never()).listIndexes();
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "[]", "{", "{\"uid\":\"demo\"} {}", "{\"uid\":\"demo\",\"uid\":\"other\"}",
      "{\"uid\":\"demo\",\"id\":{\"$oid\":\"incorrecto\"}}",
      "{\"uid\":\"demo\",\"_id\":null}", "{\"uid\":\"demo\",\"edit_revision\":3}",
      "{\"uid\":false}", "{\"uid\":\"  \"}"
  })
  void shouldRejectBeforeLookup_whenReplacementDocumentIsInvalid(String json) {
    assertThatThrownBy(() -> adapter.replace(ORIGINAL_UID, new AuditEditableDocument(0, json)))
        .as("invalid Extended JSON or reserved fields")
        .isInstanceOf(IllegalArgumentException.class);
    Mockito.verify(collection, Mockito.never()).find(any(Bson.class));
  }

  @Test
  void shouldRejectReplacement_whenUidExceedsAllowedLength() {
    String json = new Document(UID_FIELD, "a".repeat(201)).toJson();

    assertThatThrownBy(() -> adapter.replace(ORIGINAL_UID, new AuditEditableDocument(0, json)))
        .as("UID over the permitted length").isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void shouldUseExistingUniqueIndex_whenRenamingAnEvent() {
    Mockito.when(find.first()).thenReturn(new Document(ID_FIELD, ID)).thenReturn(null);
    stubIndexes(List.of(
        new Document("name", "uid_unique").append("key", new Document(UID_FIELD, 1))
            .append("unique", true).append("sparse", true)));
    Mockito.when(collection.findOneAndReplace(any(Bson.class), any(Document.class),
        any(FindOneAndReplaceOptions.class))).thenAnswer(invocation -> invocation.getArgument(1));

    assertThat(adapter.replace(ORIGINAL_UID, rename())).as("replacement with renamed UID")
        .containsEntry(UID_FIELD, "new-uid");
    Mockito.verify(collection, Mockito.never())
        .createIndex(any(Bson.class), any(IndexOptions.class));
  }

  @Test
  void shouldCreateIndexAndReportConflict_whenFirstRenameRacesWithDuplicate() {
    Mockito.when(find.first()).thenReturn(new Document(ID_FIELD, ID)).thenReturn(null);
    stubIndexes(List.of());
    Mockito.when(collection.findOneAndReplace(any(Bson.class), any(Document.class),
        any(FindOneAndReplaceOptions.class)))
        .thenThrow(new MongoException(DUPLICATE_KEY, "duplicate"));

    assertThatThrownBy(() -> adapter.replace(ORIGINAL_UID, rename()))
        .as("duplicate detected by MongoDB during the replacement")
        .isInstanceOfSatisfying(AuditEditConflictException.class, failure ->
            assertThat(failure.reason()).as("conflict reason").isEqualTo(Reason.DUPLICATE_UID));
    Mockito.verify(collection).createIndex(any(Bson.class), any(IndexOptions.class));
  }

  @Test
  void shouldRejectWithoutCheckingIndexes_whenUidAlreadyExists() {
    Mockito.when(find.first()).thenReturn(new Document(ID_FIELD, ID),
        new Document(ID_FIELD, new ObjectId()));

    assertThatThrownBy(() -> adapter.replace(ORIGINAL_UID, rename()))
        .as("duplicate found before attempting the replacement")
        .isInstanceOfSatisfying(AuditEditConflictException.class, failure ->
            assertThat(failure.reason()).as("conflict reason").isEqualTo(Reason.DUPLICATE_UID));
    Mockito.verify(collection, Mockito.never()).listIndexes();
  }

  @ParameterizedTest
  @ValueSource(ints = {DUPLICATE_KEY, 85, 86})
  void shouldReportIndexConflictReason_whenUniqueIndexCannotBeCreated(int code) {
    Mockito.when(find.first()).thenReturn(new Document(ID_FIELD, ID)).thenReturn(null);
    stubIndexes(List.of());
    Mockito.when(collection.createIndex(any(Bson.class), any(IndexOptions.class)))
        .thenThrow(new MongoException(code, "index conflict"));

    assertThatThrownBy(() -> adapter.replace(ORIGINAL_UID, rename()))
        .as("duplicate or incompatible MongoDB index")
        .isInstanceOfSatisfying(AuditEditConflictException.class, failure ->
            assertThat(failure.reason()).as("conflict reason")
                .isEqualTo(Reason.UID_INDEX_CONFLICT));
  }

  @Test
  void shouldPropagateStorageFailure_whenListingIndexesFails() {
    MongoException unavailable = new MongoException(13, "access denied");
    Mockito.when(find.first()).thenReturn(new Document(ID_FIELD, ID)).thenReturn(null);
    Mockito.when(collection.listIndexes()).thenThrow(unavailable);

    assertThatThrownBy(() -> adapter.replace(ORIGINAL_UID, rename()))
        .as("MongoDB exception raised by listIndexes").isSameAs(unavailable);
  }

  @Test
  void shouldPropagateStorageFailure_whenReplacingDocumentFails() {
    MongoException unavailable = new MongoException(13, "access denied");
    Mockito.when(find.first()).thenReturn(new Document(ID_FIELD, ID));
    Mockito.when(collection.findOneAndReplace(any(Bson.class), any(Document.class),
        any(FindOneAndReplaceOptions.class))).thenThrow(unavailable);

    assertThatThrownBy(() -> adapter.replace(ORIGINAL_UID,
        new AuditEditableDocument(0, new Document(UID_FIELD, ORIGINAL_UID).toJson())))
        .as("MongoDB exception raised by findOneAndReplace").isSameAs(unavailable);
  }

  private void stubIndexes(List<Bson> existing) {
    Mockito.doReturn(indexes).when(collection).listIndexes();
    Mockito.doReturn(new ArrayList<>(existing)).when(indexes).into(any(ArrayList.class));
  }

  private static AuditEditableDocument rename() {
    return new AuditEditableDocument(0, "{\"uid\":\"new-uid\"}");
  }
}
