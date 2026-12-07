package pe.com.scotiabank.tapp.audit.adapter.out.mongo;

import com.mongodb.ErrorCategory;
import com.mongodb.MongoException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.FindOneAndReplaceOptions;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Projections;
import com.mongodb.client.model.ReturnDocument;
import com.mongodb.client.model.Updates;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import edu.umd.cs.findbugs.annotations.SuppressMatchType;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.TimeUnit;
import org.bson.BSONException;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.json.JsonMode;
import org.bson.json.JsonWriterSettings;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import pe.com.scotiabank.tapp.audit.application.port.out.AuditEditPort;
import pe.com.scotiabank.tapp.audit.domain.AuditEditConflictException;
import pe.com.scotiabank.tapp.audit.domain.AuditEditConflictException.Reason;
import pe.com.scotiabank.tapp.audit.domain.AuditEditableDocument;
import pe.com.scotiabank.tapp.audit.domain.AuditEventEdit;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class MongoAuditEditAdapter implements AuditEditPort {
  private static final String ID = "_id";
  private static final String UID = "uid";
  private static final String REVISION = "edit_revision";
  private static final String MESSAGE = "event_message";
  private static final String UID_INDEX = "uid_unique";
  private static final String INVALID_JSON =
      "El documento debe ser un objeto Extended JSON válido.";
  private static final Map<String, Object> UID_INDEX_OPTIONS =
      Map.of("name", UID_INDEX, "key", new Document(UID, 1), "unique", true, "sparse", true);
  private static final JsonWriterSettings EDITOR_JSON =
      JsonWriterSettings.builder().outputMode(JsonMode.EXTENDED).indent(true).build();
  private static final JsonMapper STRICT_JSON =
      JsonMapper.builder()
          .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
          .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
          .build();

  private final MongoTemplate mongo;
  private final String collectionName;

  @SuppressFBWarnings(
      value = "EI_EXPOSE_REP2",
      matchType = SuppressMatchType.EXACT,
      justification = "The adapter uses the shared MongoTemplate configured by Spring.")
  public MongoAuditEditAdapter(
      MongoTemplate mongo, @Value("${app.mongodb.collection}") String collectionName) {
    this.mongo = mongo;
    this.collectionName = collectionName;
  }

  @Override
  public Map<String, Object> update(String uid, AuditEventEdit changes) {
    MongoCollection<? extends Map<String, Object>> events = mongo.getCollection(collectionName);
    Map<String, Object> current =
        requireEvent(events, uid, Projections.include(ID, REVISION, MESSAGE));
    List<Bson> conditions = conditions(current, uid, changes.expectedRevision());
    if (changes.description() != null) {
      if (current.containsKey(MESSAGE) && !(current.get(MESSAGE) instanceof Map<?, ?>)) {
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

    Map<String, Object> updated =
        events.findOneAndUpdate(
            Filters.and(conditions),
            updates(changes),
            new FindOneAndUpdateOptions()
                .returnDocument(ReturnDocument.AFTER)
                .maxTime(5, TimeUnit.SECONDS));
    return result(updated);
  }

  @Override
  public AuditEditableDocument editable(String uid) {
    Map<String, Object> event =
        requireEvent(mongo.getCollection(collectionName), uid, new Document());
    long expected = revision(event);
    event.remove(ID);
    event.remove(REVISION);
    return new AuditEditableDocument(expected, new Document(event).toJson(EDITOR_JSON));
  }

  @Override
  public Map<String, Object> replace(String uid, AuditEditableDocument replacement) {
    Map<String, Object> edit = parse(replacement.document());
    MongoCollection<? extends Map<String, Object>> events = mongo.getCollection(collectionName);
    Map<String, Object> current = requireEvent(events, uid, Projections.include(ID, REVISION));
    long expected = replacement.expectedRevision();
    List<Bson> conditions = conditions(current, uid, expected);
    String newUid = (String) edit.get(UID);
    if (!uid.equals(newUid)) {
      prepareRename(events, newUid);
    }

    Map<String, Object> target = new LinkedHashMap<>();
    target.put(ID, current.get(ID));
    target.put(REVISION, expected + 1);
    target.putAll(edit);
    try {
      return result(
          mongo.getCollection(collectionName)
              .findOneAndReplace(
                  Filters.and(conditions),
                  new Document(target),
                  new FindOneAndReplaceOptions()
                      .returnDocument(ReturnDocument.AFTER)
                      .maxTime(5, TimeUnit.SECONDS)));
    } catch (MongoException exception) {
      if (isDuplicate(exception)) {
        throw duplicateUid(exception);
      }
      throw exception;
    }
  }

  private static Map<String, Object> parse(String json) {
    Map<String, Object> document;
    try {
      document = STRICT_JSON.readTree(json).isObject() ? Document.parse(json) : null;
    } catch (JacksonException | BSONException | IllegalArgumentException exception) {
      throw new IllegalArgumentException(INVALID_JSON, exception);
    }
    if (document == null) {
      throw new IllegalArgumentException(INVALID_JSON);
    }
    if (document.containsKey(ID) || document.containsKey(REVISION)) {
      throw new IllegalArgumentException("_id y edit_revision son campos reservados.");
    }
    if (!(document.get(UID) instanceof String uid) || uid.isBlank() || uid.length() > 200) {
      throw new IllegalArgumentException(
          "El campo uid debe ser un texto no vacío de hasta 200 caracteres.");
    }
    return document;
  }

  private static void prepareRename(
      MongoCollection<? extends Map<String, Object>> events, String uid) {
    if (events.find(Filters.eq(UID, uid))
            .projection(Projections.include(ID))
            .maxTime(5, TimeUnit.SECONDS)
            .first()
        != null) {
      throw duplicateUid(null);
    }

    try {
      boolean hasUniqueIndex =
          events.listIndexes().maxTime(5, TimeUnit.SECONDS).into(new ArrayList<>()).stream()
              .anyMatch(index -> index.entrySet().containsAll(UID_INDEX_OPTIONS.entrySet()));
      if (!hasUniqueIndex) {
        events.createIndex(
            new Document(UID, 1), new IndexOptions().name(UID_INDEX).unique(true).sparse(true));
      }
    } catch (MongoException exception) {
      if (isDuplicate(exception) || exception.getCode() == 85 || exception.getCode() == 86) {
        throw new AuditEditConflictException(
            Reason.UID_INDEX_CONFLICT,
            "Revisa los UID duplicados y el índice uid_unique antes de cambiar el UID.",
            exception);
      }
      throw exception;
    }
  }

  private static boolean isDuplicate(MongoException exception) {
    return ErrorCategory.fromErrorCode(exception.getCode()) == ErrorCategory.DUPLICATE_KEY;
  }

  private static AuditEditConflictException duplicateUid(Throwable cause) {
    return new AuditEditConflictException(
        Reason.DUPLICATE_UID, "Ya existe un evento con ese UID.", cause);
  }

  private static Map<String, Object> requireEvent(
      MongoCollection<? extends Map<String, Object>> events, String uid, Bson fields) {
    Map<String, Object> event =
        events.find(Filters.eq(UID, uid)).projection(fields).maxTime(5, TimeUnit.SECONDS).first();
    if (event == null) {
      throw new NoSuchElementException("No se encontró el evento solicitado.");
    }
    return event;
  }

  private static long revision(Map<String, Object> event) {
    if (event.getOrDefault(REVISION, 0L) instanceof Number revision) {
      return revision.longValue();
    }
    throw new AuditEditConflictException();
  }

  private static List<Bson> conditions(Map<String, Object> event, String uid, long expected) {
    if (revision(event) != expected) {
      throw new AuditEditConflictException();
    }
    return new ArrayList<>(
        List.of(Filters.eq(ID, event.get(ID)), Filters.eq(UID, uid), version(expected)));
  }

  private static Map<String, Object> result(Map<String, Object> event) {
    if (event == null) {
      throw new AuditEditConflictException();
    }
    return MongoAuditDocumentJsonMapper.from(event);
  }

  private static Bson version(long expected) {
    Bson matchesExpected = Filters.eq(REVISION, expected);
    return expected == 0
        ? Filters.or(matchesExpected, Filters.exists(REVISION, false))
        : matchesExpected;
  }

  private static Bson updates(AuditEventEdit changes) {
    List<Bson> updates = new ArrayList<>();
    addIfSupplied(updates, "account_name", changes.accountName());
    addIfSupplied(updates, "session_identifier", changes.sessionIdentifier());
    addIfSupplied(updates, MESSAGE + ".app_operation_description", changes.description());
    if (changes.priority() != null) {
      updates.add(Updates.set("event_priority", changes.priority()));
      updates.add(Updates.set("event_priority_code", changes.priorityCode()));
    }
    updates.add(Updates.inc(REVISION, 1L));
    return Updates.combine(updates);
  }

  private static void addIfSupplied(List<Bson> updates, String field, String value) {
    if (value != null) {
      updates.add(Updates.set(field, value));
    }
  }
}
