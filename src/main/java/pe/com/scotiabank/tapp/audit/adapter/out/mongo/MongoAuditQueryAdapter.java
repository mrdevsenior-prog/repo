package pe.com.scotiabank.tapp.audit.adapter.out.mongo;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Aggregates;
import com.mongodb.client.model.CountOptions;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Projections;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import edu.umd.cs.findbugs.annotations.SuppressMatchType;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.bson.BsonDateTime;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import pe.com.scotiabank.tapp.audit.application.port.out.AuditQueryPort;
import pe.com.scotiabank.tapp.audit.domain.AuditAnalytics;
import pe.com.scotiabank.tapp.audit.domain.AuditCatalogs;
import pe.com.scotiabank.tapp.audit.domain.AuditEvent;
import pe.com.scotiabank.tapp.audit.domain.AuditPage;
import pe.com.scotiabank.tapp.audit.domain.AuditSearch;
import pe.com.scotiabank.tapp.audit.domain.AuditSummary;

@Repository
public class MongoAuditQueryAdapter implements AuditQueryPort {
  private static final String ID = "_id";
  private static final String UID = "uid";
  private static final String ACCOUNT_NAME = "account_name";
  private static final String APPLICATION_CODE = "event_message.app_code";
  private static final String EVENT_PRIORITY = "event_priority";
  private static final String EVENT_TIMESTAMP = "event_timestamp";
  private static final String APPLICATIONS = "applications";
  private static final String TOTAL = "total";
  private static final String HIGH_PRIORITY = "highPriority";
  private static final String TODAY = "today";
  private static final String VALUE = "value";
  private static final String COUNT = "count";
  private static final Map<String, String> SORT_FIELDS =
      Map.of(
          "timestamp",
          EVENT_TIMESTAMP,
          "account",
          ACCOUNT_NAME,
          "application",
          APPLICATION_CODE,
          "priority",
          EVENT_PRIORITY);
  private final MongoTemplate mongo;
  private final String collectionName;
  private final Clock clock;

  @SuppressFBWarnings(
      value = "EI_EXPOSE_REP2",
      matchType = SuppressMatchType.EXACT,
      justification = "The adapter uses the shared MongoTemplate configured by Spring.")
  public MongoAuditQueryAdapter(
      MongoTemplate mongo, @Value("${app.mongodb.collection}") String collectionName, Clock clock) {
    this.mongo = mongo;
    this.collectionName = collectionName;
    this.clock = clock;
  }

  @Override
  public AuditPage search(AuditSearch search) {
    Bson filter = filter(search);
    MongoCollection<? extends Map<String, Object>> events = collection();
    long total = events.countDocuments(filter, new CountOptions().maxTime(5, TimeUnit.SECONDS));
    int order = "asc".equals(search.direction()) ? 1 : -1;
    Bson sorting = new Document(SORT_FIELDS.get(search.sort()), order).append(ID, order);
    List<AuditEvent> items =
        events
            .find(filter)
            .projection(
                Projections.include(
                    UID,
                    ACCOUNT_NAME,
                    APPLICATION_CODE,
                    "event_message.operation_number",
                    "event_message.app_operation_description",
                    "audit_action",
                    "event_category",
                    EVENT_PRIORITY,
                    "event_type",
                    EVENT_TIMESTAMP))
            .sort(sorting)
            .skip(search.page() * search.size())
            .limit(search.size())
            .maxTime(5, TimeUnit.SECONDS)
            .map(this::toEvent)
            .into(new ArrayList<>());
    return new AuditPage(items, total, search.page(), search.size());
  }

  @Override
  public AuditSummary summarize(AuditSearch search) {
    LocalDate today = LocalDate.now(clock);
    Map<String, Object> result = aggregate(search, summaryFacets(today, APPLICATIONS));
    return summary(result, APPLICATIONS);
  }

  @Override
  public Optional<Map<String, Object>> findByUid(String uid) {
    Map<String, Object> event =
        collection().find(Filters.eq(UID, uid)).maxTime(5, TimeUnit.SECONDS).first();
    return Optional.ofNullable(event).map(MongoAuditDocumentJsonMapper::from);
  }

  @Override
  public AuditAnalytics analytics(AuditSearch search) {
    LocalDate today = LocalDate.now(clock);
    String applicationCount = "applicationCount";
    Map<String, Object> facets = summaryFacets(today, applicationCount);
    facets.put("daily", temporalBuckets("%Y-%m-%d"));
    facets.put("hours", temporalBuckets("%H"));
    facets.put(APPLICATIONS, categoryBuckets(APPLICATION_CODE));
    facets.put("priorities", categoryBuckets(EVENT_PRIORITY));
    facets.put("actions", categoryBuckets("audit_action"));
    facets.put(
        "undated",
        List.of(
            Aggregates.match(compareFieldType(EVENT_TIMESTAMP, "$ne", "date")),
            Aggregates.count(VALUE)));
    Map<String, Object> result = aggregate(search, facets);
    List<AuditAnalytics.Bucket> daily = buckets(result, "daily");
    String rangeStart =
        search.from() != null
            ? search.from().atZone(clock.getZone()).toLocalDate().toString()
            : daily.isEmpty() ? today.minusDays(6).toString() : daily.getFirst().key();
    String rangeEnd =
        search.to() != null
            ? search.to().minusNanos(1).atZone(clock.getZone()).toLocalDate().toString()
            : daily.isEmpty() ? today.toString() : daily.getLast().key();
    return new AuditAnalytics(
        summary(result, applicationCount),
        daily,
        buckets(result, APPLICATIONS),
        buckets(result, "priorities"),
        buckets(result, "actions"),
        buckets(result, "hours"),
        countFacet(result, "undated"),
        rangeStart,
        rangeEnd,
        clock.getZone().getId(),
        clock.instant());
  }

  private Map<String, Object> summaryFacets(LocalDate today, String applicationFacet) {
    BsonDateTime start = bsonDateTime(today.atStartOfDay(clock.getZone()).toInstant());
    BsonDateTime end = bsonDateTime(today.plusDays(1).atStartOfDay(clock.getZone()).toInstant());
    Map<String, Object> facets = new LinkedHashMap<>();
    facets.put(TOTAL, List.of(Aggregates.count(VALUE)));
    facets.put(
        applicationFacet,
        List.of(
            new Document("$group", new Document(ID, "$" + APPLICATION_CODE)),
            Aggregates.match(Filters.nin(ID, Arrays.asList(null, ""))),
            Aggregates.count(VALUE)));
    facets.put(
        HIGH_PRIORITY,
        List.of(
            Aggregates.match(Filters.in(EVENT_PRIORITY, "HIGH", "CRITICAL")),
            Aggregates.count(VALUE)));
    facets.put(
        TODAY,
        List.of(
            Aggregates.match(
                new Document(EVENT_TIMESTAMP, new Document("$gte", start).append("$lt", end))),
            Aggregates.count(VALUE)));
    return facets;
  }

  private Map<String, Object> aggregate(AuditSearch search, Map<String, Object> facets) {
    return collection()
        .aggregate(
            List.of(Aggregates.match(filter(search)), new Document("$facet", new Document(facets))))
        .maxTime(5, TimeUnit.SECONDS)
        .first();
  }

  private static AuditSummary summary(Map<String, Object> result, String applicationFacet) {
    return new AuditSummary(
        countFacet(result, TOTAL),
        countFacet(result, applicationFacet),
        countFacet(result, HIGH_PRIORITY),
        countFacet(result, TODAY));
  }

  private List<Bson> temporalBuckets(String format) {
    return List.of(
        Aggregates.match(compareFieldType(EVENT_TIMESTAMP, "$eq", "date")),
        new Document(
            "$group",
            new Document(
                    ID,
                    new Document(
                        "$dateToString",
                        new Document("format", format)
                            .append("date", "$" + EVENT_TIMESTAMP)
                            .append("timezone", clock.getZone().getId())))
                .append(COUNT, new Document("$sum", 1))),
        new Document("$sort", new Document(ID, 1)));
  }

  private static List<Bson> categoryBuckets(String field) {
    Bson normalized = new Document("$ifNull", List.of("$" + field, ""));
    Bson key =
        new Document(
            "$cond",
            List.of(new Document("$eq", List.of(normalized, "")), "Sin dato", "$" + field));
    return List.of(
        new Document("$group", new Document(ID, key).append(COUNT, new Document("$sum", 1))),
        new Document("$sort", new Document(COUNT, -1).append(ID, 1)));
  }

  private static List<AuditAnalytics.Bucket> buckets(Map<String, Object> result, String name) {
    if (result == null) {
      return List.of();
    }
    List<?> rows = (List<?>) result.get(name);
    return rows == null
        ? List.of()
        : rows.stream()
            .map(
                value -> {
                  Map<?, ?> row = (Map<?, ?>) value;
                  return new AuditAnalytics.Bucket(
                      Objects.toString(row.get(ID), "Sin dato"),
                      ((Number) row.get(COUNT)).longValue());
                })
            .toList();
  }

  @Override
  public AuditCatalogs catalogs() {
    return new AuditCatalogs(values(APPLICATION_CODE), values(EVENT_PRIORITY));
  }

  @Override
  public void checkConnection() {
    mongo.getDb().runCommand(new Document("ping", 1));
  }

  private MongoCollection<? extends Map<String, Object>> collection() {
    return mongo.getCollection(collectionName);
  }

  private List<String> values(String field) {
    return collection()
        .distinct(field, compareFieldType(field, "$eq", "string"), String.class)
        .maxTime(5, TimeUnit.SECONDS)
        .into(new ArrayList<>())
        .stream()
        .filter(value -> !value.isBlank())
        .sorted()
        .toList();
  }

  private static Bson compareFieldType(String field, String comparison, String type) {
    return new Document(
        "$expr", new Document(comparison, List.of(new Document("$type", "$" + field), type)));
  }

  private Bson filter(AuditSearch search) {
    List<Bson> conditions = new ArrayList<>();
    if (!search.q().isEmpty()) {
      String literal = Pattern.quote(search.q());
      conditions.add(
          Filters.or(
              List.of(
                      UID,
                      ACCOUNT_NAME,
                      "session_identifier",
                      "event_message.operation_number",
                      "event_message.number_id",
                      "event_message.bt_account")
                  .stream()
                  .map(field -> Filters.regex(field, literal, "i"))
                  .toList()));
    }
    if (!search.application().isEmpty()) {
      conditions.add(Filters.eq(APPLICATION_CODE, search.application()));
    }
    if (!search.priority().isEmpty()) {
      conditions.add(Filters.eq(EVENT_PRIORITY, search.priority()));
    }
    if (search.from() != null) {
      conditions.add(Filters.gte(EVENT_TIMESTAMP, bsonDateTime(search.from())));
    }
    if (search.to() != null) {
      conditions.add(Filters.lt(EVENT_TIMESTAMP, bsonDateTime(search.to())));
    }
    return conditions.isEmpty() ? new Document() : Filters.and(conditions);
  }

  private AuditEvent toEvent(Map<String, Object> doc) {
    Map<?, ?> message = doc.get("event_message") instanceof Map<?, ?> value ? value : null;
    return new AuditEvent(
        text(doc, UID),
        text(doc, ACCOUNT_NAME),
        text(message, "app_code"),
        text(message, "operation_number"),
        text(doc, "audit_action"),
        text(doc, "event_category"),
        text(doc, EVENT_PRIORITY),
        text(doc, "event_type"),
        instant(doc.get(EVENT_TIMESTAMP)),
        text(message, "app_operation_description"));
  }

  private static String text(Map<?, ?> doc, String key) {
    Object value = doc == null ? null : doc.get(key);
    return value == null ? "" : value.toString();
  }

  private static Instant instant(Object value) {
    if (value instanceof Date date) {
      return date.toInstant();
    }
    if (value instanceof Instant timestamp) {
      return timestamp;
    }
    return null;
  }

  private static BsonDateTime bsonDateTime(Instant instant) {
    return new BsonDateTime(instant.toEpochMilli());
  }

  private static long countFacet(Map<String, Object> result, String key) {
    if (result == null) {
      return 0;
    }
    List<?> values = (List<?>) result.get(key);
    return values == null || values.isEmpty()
        ? 0
        : ((Number) ((Map<?, ?>) values.getFirst()).get(VALUE)).longValue();
  }
}
