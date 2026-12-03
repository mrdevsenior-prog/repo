package pe.com.scotiabank.tapp.audit.adapter.out.mongo;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.exists;
import static com.mongodb.client.model.Filters.or;
import static com.mongodb.client.model.Updates.combine;
import static com.mongodb.client.model.Updates.inc;
import static com.mongodb.client.model.Updates.set;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.Projections;
import com.mongodb.client.model.ReturnDocument;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.TimeUnit;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import pe.com.scotiabank.tapp.audit.application.port.out.AuditEditPort;
import pe.com.scotiabank.tapp.audit.domain.AuditEditConflictException;
import pe.com.scotiabank.tapp.audit.domain.AuditEventEdit;

@Repository
public class MongoAuditEditAdapter implements AuditEditPort {
  private static final String REVISION = "edit_revision";
  private static final String MESSAGE = "event_message";

  private final MongoTemplate mongo;
  private final String collectionName;

  public MongoAuditEditAdapter(
      MongoTemplate mongo, @Value("${app.mongodb.collection}") String collectionName) {
    this.mongo = mongo;
    this.collectionName = collectionName;
  }

  @Override
  public Map<String, Object> update(String uid, AuditEventEdit changes) {
    MongoCollection<Document> events = mongo.getCollection(collectionName);
    Document current =
        events
            .find(eq("uid", uid))
            .projection(Projections.include("_id", REVISION, MESSAGE))
            .maxTime(5, TimeUnit.SECONDS)
            .first();
    if (current == null) {
      throw new NoSuchElementException("No se encontró el evento solicitado.");
    }
    long expected = changes.expectedRevision();
    if (!(current.getOrDefault(REVISION, 0L) instanceof Number revision)
        || revision.longValue() != expected) {
      throw new AuditEditConflictException();
    }
    List<Bson> conditions =
        new ArrayList<>(List.of(eq("_id", current.get("_id")), eq("uid", uid), version(expected)));
    if (changes.description() != null) {
      if (current.containsKey(MESSAGE) && !(current.get(MESSAGE) instanceof Document)) {
        throw new IllegalArgumentException(
            "La descripción de este registro no se puede modificar por su formato original.");
      }
      conditions.add(
          new Document(
              "$expr",
              new Document(
                  "$in",
                  List.of(new Document("$type", "$" + MESSAGE), List.of("object", "missing")))));
    }

    Document updated =
        events.findOneAndUpdate(
            and(conditions),
            updates(changes),
            new FindOneAndUpdateOptions()
                .returnDocument(ReturnDocument.AFTER)
                .maxTime(5, TimeUnit.SECONDS));
    if (updated == null) {
      throw new AuditEditConflictException();
    }
    return MongoAuditDocumentJson.from(updated);
  }

  private static Bson version(long expected) {
    Bson matchesExpected = eq(REVISION, expected);
    return expected == 0 ? or(matchesExpected, exists(REVISION, false)) : matchesExpected;
  }

  private static Bson updates(AuditEventEdit changes) {
    List<Bson> updates = new ArrayList<>();
    addIfSupplied(updates, "account_name", changes.accountName());
    addIfSupplied(updates, "session_identifier", changes.sessionIdentifier());
    addIfSupplied(updates, MESSAGE + ".app_operation_description", changes.description());
    if (changes.priority() != null) {
      updates.add(set("event_priority", changes.priority()));
      updates.add(set("event_priority_code", changes.priorityCode()));
    }
    updates.add(inc(REVISION, 1L));
    return combine(updates);
  }

  private static void addIfSupplied(List<Bson> updates, String field, String value) {
    if (value != null) {
      updates.add(set(field, value));
    }
  }
}
