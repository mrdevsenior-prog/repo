package pe.com.scotiabank.tapp.audit.adapter.out.mongo;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mongodb.MongoClientSettings;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import java.util.Map;
import java.util.NoSuchElementException;
import org.bson.BsonDocument;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import pe.com.scotiabank.tapp.audit.domain.AuditEditConflictException;
import pe.com.scotiabank.tapp.audit.domain.AuditEventEdit;

@SuppressWarnings({"unchecked", "rawtypes"})
class MongoAuditEditAdapterUnitTest {
  private final MongoTemplate mongo = mock(MongoTemplate.class);
  private final MongoCollection<Document> collection = mock(MongoCollection.class);
  private final FindIterable<Document> find = mock(FindIterable.class, RETURNS_SELF);
  private final MongoAuditEditAdapter adapter = new MongoAuditEditAdapter(mongo, "events");

  @BeforeEach
  void stubLookup() {
    when(mongo.getCollection("events")).thenReturn(collection);
    when(collection.find(any(Bson.class))).thenReturn(find);
  }

  @Test
  void matchesLegacyRevisionAndAtomicallyChangesOnlyTheSupportedFields() {
    when(find.first()).thenReturn(new Document("_id", "original")
        .append("event_message", new Document("app_code", "TAPP")));
    when(collection.findOneAndUpdate(any(Bson.class), any(Bson.class),
        any(FindOneAndUpdateOptions.class))).thenReturn(new Document("edit_revision", 1L));
    var edit = new AuditEventEdit(0L, "cuenta", "sesión", "MEDIUM", "descripción");
    assertEquals(Map.of("edit_revision", 1L), adapter.update("uid", edit));

    var filter = ArgumentCaptor.forClass(Bson.class);
    var update = ArgumentCaptor.forClass(Bson.class);
    verify(collection).findOneAndUpdate(filter.capture(), update.capture(),
        any(FindOneAndUpdateOptions.class));
    BsonDocument fields = bson(update.getValue()).getDocument("$set");
    assertAll(
        () -> assertTrue(bson(filter.getValue()).toJson().contains("$exists")),
        () -> assertEquals(5, fields.size()),
        () -> assertEquals(
            "descripción", fields.getString("event_message.app_operation_description").getValue()),
        () -> assertEquals("10", fields.getString("event_priority_code").getValue()),
        () -> assertEquals(1L, bson(update.getValue()).getDocument("$inc")
            .getInt64("edit_revision").getValue()));
  }

  @Test
  void rejectsMissingEventsStaleRevisionsAndMalformedDescription() {
    var edit = new AuditEventEdit(1L, null, null, null, "descripción");
    when(find.first()).thenReturn(
        null,
        new Document("edit_revision", "1"),
        new Document("edit_revision", 2L),
        new Document("edit_revision", 1L).append("event_message", 3));
    assertThrows(NoSuchElementException.class, () -> adapter.update("uid", edit));
    assertThrows(AuditEditConflictException.class, () -> adapter.update("uid", edit));
    assertThrows(AuditEditConflictException.class, () -> adapter.update("uid", edit));
    assertThrows(IllegalArgumentException.class, () -> adapter.update("uid", edit));
    verify(collection, never()).findOneAndUpdate(any(Bson.class), any(Bson.class),
        any(FindOneAndUpdateOptions.class));
  }

  @Test
  void supportsMissingMessageAndReportsConcurrentWrite() {
    when(find.first()).thenReturn(new Document("_id", "original").append("edit_revision", 1L));
    when(collection.findOneAndUpdate(any(Bson.class), any(Bson.class),
        any(FindOneAndUpdateOptions.class)))
        .thenReturn(new Document("edit_revision", 2L))
        .thenReturn(null);
    var description = new AuditEventEdit(1L, null, null, null, "descripción");
    var account = new AuditEventEdit(1L, "cuenta", null, null, null);
    assertEquals(Map.of("edit_revision", 2L), adapter.update("uid", description));
    assertThrows(AuditEditConflictException.class, () -> adapter.update("uid", account));
  }

  private static BsonDocument bson(Bson value) {
    return value.toBsonDocument(Document.class, MongoClientSettings.getDefaultCodecRegistry());
  }
}
