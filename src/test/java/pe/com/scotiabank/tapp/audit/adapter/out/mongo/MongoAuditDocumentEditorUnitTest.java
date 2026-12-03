package pe.com.scotiabank.tapp.audit.adapter.out.mongo;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mongodb.MongoException;
import com.mongodb.client.FindIterable;
import com.mongodb.client.ListIndexesIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndReplaceOptions;
import com.mongodb.client.model.IndexOptions;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import pe.com.scotiabank.tapp.audit.domain.AuditEditConflictException;
import pe.com.scotiabank.tapp.audit.domain.AuditEditConflictException.Reason;
import pe.com.scotiabank.tapp.audit.domain.AuditEditableDocument;

@SuppressWarnings({"unchecked", "rawtypes"})
class MongoAuditDocumentEditorUnitTest {
  private static final ObjectId ID = new ObjectId("000000000000000000000001");

  private final MongoTemplate mongo = mock(MongoTemplate.class);
  private final MongoCollection<Document> collection = mock(MongoCollection.class);
  private final FindIterable<Document> find = mock(FindIterable.class, RETURNS_SELF);
  private final ListIndexesIterable<Document> indexes =
      mock(ListIndexesIterable.class, RETURNS_SELF);
  private final MongoAuditEditAdapter adapter = new MongoAuditEditAdapter(mongo, "events");

  @BeforeEach
  void stubLookup() {
    when(mongo.getCollection("events")).thenReturn(collection);
    when(collection.find(any(Bson.class))).thenReturn(find);
  }

  @Test
  void preparesAnEditableCopyPreservingTheBsonTypes() {
    Date at = Date.from(Instant.parse("2026-12-03T11:07:00Z"));
    long identifier = 9_007_199_254_740_993L;
    Document event =
        new Document("_id", ID)
            .append("uid", "demo")
            .append("edit_revision", 2L)
            .append("extended_id", identifier)
            .append("event_timestamp", at);
    when(find.first()).thenReturn(event);
    AuditEditableDocument editable = adapter.editable("demo");
    Document copy = Document.parse(editable.document());
    assertAll(
        () -> assertEquals(2, editable.expectedRevision()),
        () -> assertTrue(editable.document().contains("$numberLong")),
        () -> assertEquals(identifier, copy.getLong("extended_id")),
        () -> assertEquals(at, copy.getDate("event_timestamp")),
        () -> assertFalse(copy.containsKey("_id")),
        () -> assertFalse(copy.containsKey("edit_revision")));
  }

  @Test
  void replacesAllBusinessFieldsWithTheOldIdentityAndIncrementedRevision() {
    when(find.first()).thenReturn(new Document("_id", ID));
    when(collection.findOneAndReplace(any(Bson.class), any(Document.class),
        any(FindOneAndReplaceOptions.class))).thenAnswer(invocation -> invocation.getArgument(1));
    AuditEditableDocument edit =
        new AuditEditableDocument(0, """
            {"uid":"demo","event_message":{"changed":true},
             "event_timestamp":{"$date":"2026-12-03T11:07:00Z"},"added":null}
            """);
    var changed = adapter.replace("demo", edit);
    var update = ArgumentCaptor.forClass(Document.class);
    verify(collection).findOneAndReplace(any(Bson.class), update.capture(),
        any(FindOneAndReplaceOptions.class));
    assertAll(
        () -> assertEquals(ID, update.getValue().getObjectId("_id")),
        () -> assertEquals(1L, changed.get("edit_revision")),
        () -> assertEquals("2026-12-03T11:07:00Z", changed.get("event_timestamp")),
        () -> assertTrue(changed.containsKey("added")),
        () -> assertFalse(changed.containsKey("account_name")));
    verify(collection, never()).listIndexes();
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "[]", "{", "{\"uid\":\"demo\"} {}", "{\"uid\":\"demo\",\"uid\":\"other\"}",
      "{\"uid\":\"demo\",\"id\":{\"$oid\":\"incorrecto\"}}",
      "{\"uid\":\"demo\",\"_id\":null}", "{\"uid\":\"demo\",\"edit_revision\":3}",
      "{\"uid\":false}", "{\"uid\":\"  \"}"
  })
  void rejectsInvalidDocumentsBeforeLookup(String json) {
    assertThrows(IllegalArgumentException.class,
        () -> adapter.replace("demo", new AuditEditableDocument(0, json)));
    verify(collection, never()).find(any(Bson.class));
  }

  @Test
  void rejectsUnsupportedUidLength() {
    String json = new Document("uid", "a".repeat(201)).toJson();
    assertThrows(IllegalArgumentException.class,
        () -> adapter.replace("demo", new AuditEditableDocument(0, json)));
  }

  @Test
  void renamesUsingTheExistingUniqueUidIndex() {
    when(find.first()).thenReturn(new Document("_id", ID)).thenReturn(null);
    stubIndexes(List.of(
        new Document("name", "uid_unique").append("key", new Document("uid", 1))
            .append("unique", true).append("sparse", true)));
    when(collection.findOneAndReplace(any(Bson.class), any(Document.class),
        any(FindOneAndReplaceOptions.class))).thenAnswer(invocation -> invocation.getArgument(1));
    assertEquals("new-uid", adapter.replace("demo", rename()).get("uid"));
    verify(collection, never()).createIndex(any(Bson.class), any(IndexOptions.class));
  }

  @Test
  void createsTheIndexOnFirstRenameAndMapsDuplicateRaces() {
    when(find.first()).thenReturn(new Document("_id", ID)).thenReturn(null);
    stubIndexes(List.of());
    when(collection.findOneAndReplace(any(Bson.class), any(Document.class),
        any(FindOneAndReplaceOptions.class))).thenThrow(new MongoException(11000, "duplicate"));
    var failure = assertThrows(AuditEditConflictException.class,
        () -> adapter.replace("demo", rename()));
    assertEquals(Reason.DUPLICATE_UID, failure.reason());
    verify(collection).createIndex(any(Bson.class), any(IndexOptions.class));
  }

  @Test
  void rejectsKnownDuplicateWithoutTouchingIndexes() {
    when(find.first()).thenReturn(new Document("_id", ID), new Document("_id", new ObjectId()));
    var failure = assertThrows(AuditEditConflictException.class,
        () -> adapter.replace("demo", rename()));
    assertEquals(Reason.DUPLICATE_UID, failure.reason());
    verify(collection, never()).listIndexes();
  }

  @ParameterizedTest
  @ValueSource(ints = {11000, 85, 86})
  void reportsIndexConflictsWithClearReason(int code) {
    when(find.first()).thenReturn(new Document("_id", ID)).thenReturn(null);
    stubIndexes(List.of());
    when(collection.createIndex(any(Bson.class), any(IndexOptions.class)))
        .thenThrow(new MongoException(code, "index conflict"));
    var failure = assertThrows(AuditEditConflictException.class,
        () -> adapter.replace("demo", rename()));
    assertEquals(Reason.UID_INDEX_CONFLICT, failure.reason());
  }

  @Test
  void propagatesUnavailableStorageFromBothIndexAndReplaceOperations() {
    var unavailable = new MongoException(13, "access denied");
    when(find.first()).thenReturn(new Document("_id", ID)).thenReturn(null);
    when(collection.listIndexes()).thenThrow(unavailable);
    assertSame(unavailable, assertThrows(MongoException.class,
        () -> adapter.replace("demo", rename())));
    when(find.first()).thenReturn(new Document("_id", ID));
    when(collection.findOneAndReplace(any(Bson.class), any(Document.class),
        any(FindOneAndReplaceOptions.class))).thenThrow(unavailable);
    assertSame(unavailable, assertThrows(MongoException.class,
        () -> adapter.replace("demo", new AuditEditableDocument(0, "{\"uid\":\"demo\"}"))));
  }

  private void stubIndexes(List<Document> existing) {
    when(collection.listIndexes()).thenReturn(indexes);
    doReturn(new ArrayList<>(existing)).when(indexes).into(any(ArrayList.class));
  }

  private static AuditEditableDocument rename() {
    return new AuditEditableDocument(0, "{\"uid\":\"new-uid\"}");
  }
}
