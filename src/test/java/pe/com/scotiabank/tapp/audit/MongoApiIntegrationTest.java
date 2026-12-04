package pe.com.scotiabank.tapp.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.bson.BsonDateTime;
import org.bson.BsonInt64;
import org.bson.BsonObjectId;
import org.bson.BsonValue;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.json.JsonMode;
import org.bson.json.JsonWriterSettings;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.NullNode;

@SpringBootTest(
    classes = AuditApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(MongoApiIntegrationTest.FrozenTime.class)
@EnabledIfEnvironmentVariable(named = "MONGODB_TEST_URI", matches = ".+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MongoApiIntegrationTest {
  private static final String DATABASE =
      "audit_query_test_" + UUID.randomUUID().toString().replace("-", "");
  private static final String COLLECTION = "tapp_audit_events";
  private static final String API_ROOT = "/api/v1/audit";
  private static final String EVENTS_PATH = "/events";
  private static final String JSON_CONTENT_TYPE = "application/json";
  private static final String TAPP = "TAPP";
  private static final String B3QX = "B3QX";
  private static final String HIGH = "HIGH";
  private static final String LOW = "LOW";
  private static final String NORMAL = "NORMAL";
  private static final String LIMA_DAY = "2026-11-13";
  private static final String PREVIOUS_LIMA_DAY = "2026-11-12";
  private static final String LIMA = "America/Lima";
  private static final String TOTAL = "total";
  private static final String HIGH_PRIORITY = "highPriority";
  private static final String TODAY = "today";
  private static final String DESCRIPTION = "description";
  private static final String RANGE_START = "rangeStart";
  private static final String RANGE_END = "rangeEnd";
  private static final String ITEMS = "items";
  private static final String UID = "uid";
  private static final String FIRST_UID = "uid-1";
  private static final String APPLICATIONS = "applications";
  private static final String ID = "_id";
  private static final String EVENT_TIMESTAMP = "event_timestamp";
  private static final String EVENT_MESSAGE = "event_message";
  private static final String CHANNEL_HEADER = "channel_payload_header";
  private static final String VALUE = "value";
  private static final String CODE = "code";
  private static final String EXPECTED_REVISION = "expectedRevision";
  private static final String ACCOUNT_NAME = "account_name";
  private static final String SESSION_IDENTIFIER = "session_identifier";
  private static final String EDIT_REVISION = "edit_revision";
  private static final String DOCUMENT = "document";
  private static final String KEY = "key";
  private static final String PRIORITIES = "priorities";
  private static final String SUMMARY = "summary";
  private static final String DAILY = "daily";
  private static final String COUNT = "count";
  private static final String HOURS = "hours";
  private static final String ACTIONS = "actions";
  private static final String LOG_TIMESTAMP = "log_timestamp";
  private static final String PAYLOAD_DETAIL = "channel_payload_detail";
  private static final String SEQUENCE = "sequence";
  private static final long LARGE_SEQUENCE = 9_007_199_254_740_993L;
  private static final String ADDITIONAL_SOURCE = "origen_adicional";
  private static final String UNDATED = "undated";
  private static final String APP_CODE = "app_code";
  private static final String EDIT_CONFLICT = "EDIT_CONFLICT";
  private static final String FIRST_OBJECT_ID_HEX = "000000000000000000000001";
  private static final String ANALYTICS_PATH = "/analytics";
  private static final String FIRST_EVENT = EVENTS_PATH + "/" + FIRST_UID;
  private static final String REPLACEMENT_UID = "uid-reemplazado";
  private static final String REPLACEMENT_EVENT = EVENTS_PATH + "/" + REPLACEMENT_UID;
  private static final String EDITABLE_FIRST_EVENT = FIRST_EVENT + "/editable";
  private static final Instant FIRST_TIMESTAMP = Instant.parse("2026-11-13T16:00:00Z");
  private static final Instant REPLACEMENT_TIMESTAMP = Instant.parse("2026-11-13T17:45:00Z");
  private static final List<String> ANALYTICS_DIMENSIONS =
      List.of(DAILY, HOURS, APPLICATIONS, PRIORITIES, ACTIONS);
  private static final List<String> EXPECTED_PRIORITIES = List.of(HIGH, LOW, NORMAL);
  private static final JsonWriterSettings EXTENDED_JSON =
      JsonWriterSettings.builder().outputMode(JsonMode.EXTENDED).build();
  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

  @Autowired private MongoTemplate mongo;
  @Autowired private Environment environment;
  @Autowired private JsonMapper mapper;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    registry.add("spring.mongodb.uri", () -> System.getenv("MONGODB_TEST_URI"));
    registry.add("spring.mongodb.database", () -> DATABASE);
    registry.add("app.mongodb.collection", () -> COLLECTION);
  }

  @BeforeEach
  void seedIsolatedDatabase() {
    assertThat(mongo.getDb().getName())
        .as("isolated database for test fixtures")
        .isEqualTo(DATABASE);
    mongo.getCollection(COLLECTION).deleteMany(new Document());
    mongo
        .getCollection(COLLECTION)
        .insertMany(
            List.of(
                    event(1, TAPP, HIGH, "demo.usuario", FIRST_TIMESTAMP),
                    event(2, B3QX, LOW, "demo.literal[0]", Instant.parse("2026-11-12T16:00:00Z")),
                    event(3, TAPP, NORMAL, "demo.operador", FIRST_TIMESTAMP),
                    event(4, B3QX, HIGH, "demo.usuario", Instant.parse("2026-11-13T00:30:00Z")))
                .stream()
                .map(Document::new)
                .toList());
  }

  @AfterAll
  void cleanIsolatedDatabase() {
    if (DATABASE.equals(mongo.getDb().getName())) {
      mongo.getDb().drop();
    }
  }

  @Test
  void shouldPageInStableOrder_whenEventsHaveEqualTimestamps()
      throws IOException, InterruptedException {
    JsonNode first = json("/events?size=1");
    JsonNode second = json("/events?size=1&page=1");
    assertThat(first.get(TOTAL).intValue()).as(TOTAL).isEqualTo(4);
    assertThat(first.get(ITEMS).get(0).get(UID).stringValue())
        .as(UID)
        .isEqualTo("uid-3");
    assertThat(second.get(ITEMS).get(0).get(UID).stringValue())
        .as(UID)
        .isEqualTo(FIRST_UID);
  }

  @Test
  void shouldCombineFilters_whenApplicationAndPriorityAreProvided()
      throws IOException, InterruptedException {
    JsonNode result = json("/events?application=TAPP&priority=HIGH");
    assertThat(result.get(TOTAL).intValue()).as(TOTAL).isEqualTo(1);
    assertThat(result.get(ITEMS).get(0).get(UID).stringValue())
        .as(UID)
        .isEqualTo(FIRST_UID);
  }

  @Test
  void shouldSearchLiterally_whenTextContainsRegexMetacharacters()
      throws IOException, InterruptedException {
    assertThat(json("/events?q=" + encode(".*")).get(TOTAL).numberValue().intValue())
        .as(TOTAL)
        .isEqualTo(0);
    assertThat(json("/events?q=" + encode("LITERAL[0]")).get(TOTAL).intValue())
        .as(TOTAL)
        .isEqualTo(1);
  }

  @Test
  void shouldFindEvent_whenQueryMatchesOperationDocumentOrSession()
      throws IOException, InterruptedException {
    assertThat(json("/events?q=OP-001").get(TOTAL).intValue())
        .as(TOTAL)
        .isEqualTo(1);
    assertThat(json("/events?q=DOC-002").get(TOTAL).intValue())
        .as(TOTAL)
        .isEqualTo(1);
    assertThat(json("/events?q=session-003").get(TOTAL).intValue())
        .as(TOTAL)
        .isEqualTo(1);
  }

  @Test
  void shouldRespectHalfOpenRange_whenDateFiltersIncludeOffsets()
      throws IOException, InterruptedException {
    JsonNode result =
        json(
            "/events?from="
                + encode("2026-11-13T00:00:00-05:00")
                + "&to="
                + encode("2026-11-14T00:00:00-05:00"));
    assertThat(result.get(TOTAL).intValue()).as(TOTAL).isEqualTo(2);
  }

  @Test
  void shouldSummarizeAllMatchingEvents_whenCountingByLimaDay()
      throws IOException, InterruptedException {
    JsonNode result = json("/summary");
    assertThat(tuple(
            result.get(TOTAL).intValue(),
            result.get(APPLICATIONS).intValue(),
            result.get(HIGH_PRIORITY).intValue(),
            result.get(TODAY).intValue()))
        .as("unfiltered summary: total, applications, high priority, current Lima day")
        .isEqualTo(tuple(4, 2, 2, 2));
    JsonNode filtered = json("/summary?application=B3QX");
    assertThat(tuple(
            filtered.get(TOTAL).intValue(),
            filtered.get(HIGH_PRIORITY).intValue(),
            filtered.get(TODAY).numberValue().intValue()))
        .as("filtered summary: total, high priority, current Lima day")
        .isEqualTo(tuple(2, 1, 0));
  }

  @Test
  void shouldNormalizeBsonAndKeepDynamicPayload_whenReadingEventDetail()
      throws IOException, InterruptedException {
    JsonNode result = json(FIRST_EVENT);
    assertThat(tuple(result.get(ID).stringValue(), result.get(EVENT_TIMESTAMP).stringValue()))
        .as("normalized BSON identity and timestamp")
        .isEqualTo(tuple(FIRST_OBJECT_ID_HEX, FIRST_TIMESTAMP.toString()));
    JsonNode header = result.get(EVENT_MESSAGE).get(CHANNEL_HEADER);
    assertThat(header.get("nullable")).as("explicit null header").isEqualTo(NullNode.instance);
    assertThat(header.get("dynamic").get(0).get(VALUE).stringValue())
        .as(VALUE)
        .isEqualTo("kept");
  }

  @Test
  void shouldReturnNotFound_whenUidDoesNotExist() throws IOException, InterruptedException {
    HttpResponse<String> response = get("/events/not-found");
    assertThat(response.statusCode()).as("response HTTP status").isEqualTo(404);
    assertThat(mapper.readTree(response.body()).get(CODE).stringValue())
        .as(CODE)
        .isEqualTo("EVENT_NOT_FOUND");
  }

  @Test
  void shouldSaveUpdatedFields_whenExistingEventIsPatched()
      throws IOException, InterruptedException {
    HttpResponse<String> response = patchFirstEvent();
    assertThat(response.statusCode()).as("%s", response.body()).isEqualTo(200);
    JsonNode updated = mapper.readTree(response.body());
    JsonNode message = updated.get(EVENT_MESSAGE);
    assertThat(tuple(
            updated.get(UID).stringValue(),
            updated.get(ID).stringValue(),
            updated.get(EVENT_TIMESTAMP).stringValue(),
            updated.get(ACCOUNT_NAME).stringValue(),
            updated.get(SESSION_IDENTIFIER).stringValue(),
            updated.get("event_priority_code").stringValue(),
            message.get(APP_CODE).stringValue(),
            message.get("app_operation_description").stringValue(),
            message.get(CHANNEL_HEADER).has("dynamic"),
            updated.get(EDIT_REVISION).longValue()))
        .as("patched identity, timestamp, account, session, priority, message, and revision")
        .isEqualTo(tuple(
            FIRST_UID, FIRST_OBJECT_ID_HEX, FIRST_TIMESTAMP.toString(), "demo.corregido", "", "00",
            TAPP, "Operación corregida", true, 1L));
    assertThat(json(FIRST_EVENT)).as("persisted patch").isEqualTo(updated);
  }

  @Test
  void shouldRejectPatch_whenClientRevisionIsStale() throws IOException, InterruptedException {
    HttpResponse<String> saved = patchFirstEvent();
    assertThat(saved.statusCode()).as("%s", saved.body()).isEqualTo(200);
    HttpResponse<String> stale =
        patch(FIRST_UID, new Document(EXPECTED_REVISION, 0).append(DESCRIPTION, "Desactualizada"));
    assertThat(tuple(stale.statusCode(), mapper.readTree(stale.body()).get(CODE).stringValue()))
        .as("stale patch status and error code")
        .isEqualTo(tuple(409, EDIT_CONFLICT));
    assertThat(json(FIRST_EVENT))
        .as("event after stale patch")
        .isEqualTo(mapper.readTree(saved.body()));
  }

  @Test
  void shouldRejectPatch_whenInputIsInvalidOrUidIsMissing()
      throws IOException, InterruptedException {
    HttpResponse<String> invalid =
        patch(FIRST_UID, new Document(EXPECTED_REVISION, 0).append("priority", "INVALIDA"));
    HttpResponse<String> missing =
        patch("absent", new Document(EXPECTED_REVISION, 0).append("accountName", "demo"));
    assertThat(invalid.statusCode()).as("invalid HTTP status").isEqualTo(400);
    assertThat(missing.statusCode()).as("missing HTTP status").isEqualTo(404);
    assertThat(json(FIRST_EVENT).has(EDIT_REVISION)).as("revision after rejected patch").isFalse();
  }

  @Test
  void shouldReturnBsonTypesWithoutTechnicalFields_whenReadingEditableEvent()
      throws IOException, InterruptedException {
    seedLargeSequence();
    JsonNode editable = json(EDITABLE_FIRST_EVENT);
    Map<String, Object> replacement = Document.parse(editable.get(DOCUMENT).stringValue());
    long originalLogTimestamp =
        new Document(replacement).toBsonDocument().getDateTime(LOG_TIMESTAMP).getValue();
    assertThat(editable.get(EXPECTED_REVISION).numberValue().longValue())
        .as(EXPECTED_REVISION)
        .isZero();
    assertThat(replacement).as("editable draft").doesNotContainKeys(ID, EDIT_REVISION);
    assertThat(tuple(replacement.get(SEQUENCE), originalLogTimestamp))
        .as("editable BSON sequence and log timestamp")
        .isEqualTo(tuple(LARGE_SEQUENCE, FIRST_TIMESTAMP.toEpochMilli()));
  }

  @Test
  void shouldPreserveIdentityAndBsonTypes_whenEntireEventIsReplaced()
      throws IOException, InterruptedException {
    seedLargeSequence();
    JsonNode editable = json(EDITABLE_FIRST_EVENT);
    Map<String, Object> replacement = Document.parse(editable.get(DOCUMENT).stringValue());
    replacement.remove(SESSION_IDENTIFIER);
    replacement.put(UID, REPLACEMENT_UID);
    BsonDateTime changedEventTimestamp = new BsonDateTime(REPLACEMENT_TIMESTAMP.toEpochMilli());
    replacement.put(EVENT_TIMESTAMP, changedEventTimestamp);
    replacement.put(ADDITIONAL_SOURCE, new Document("sistema", "demo"));
    Map<String, Object> message = ((Document) replacement).get(EVENT_MESSAGE, Document.class);
    message.put(APP_CODE, B3QX);
    ((Document) message.get(CHANNEL_HEADER))
        .put(
            PAYLOAD_DETAIL,
            List.of(new Document(KEY, "amount").append(VALUE, "875.50")));

    HttpResponse<String> response = replace(FIRST_UID, 0, extendedJson(replacement));
    assertThat(response.statusCode()).as("%s", response.body()).isEqualTo(200);
    Bson stored = Objects.requireNonNull(
        mongo.getCollection(COLLECTION).find(new Document(UID, REPLACEMENT_UID)).first(),
        "replacement must be stored at the new UID");
    Map<String, BsonValue> storedFields = stored.toBsonDocument();
    assertThat(storedFields)
        .as("persisted fields and BSON types after replacement")
        .containsAllEntriesOf(Map.of(
            ID, new BsonObjectId(new ObjectId(FIRST_OBJECT_ID_HEX)),
            EVENT_TIMESTAMP, changedEventTimestamp,
            LOG_TIMESTAMP, new BsonDateTime(FIRST_TIMESTAMP.toEpochMilli()),
            SEQUENCE, new BsonInt64(LARGE_SEQUENCE),
            ADDITIONAL_SOURCE, new Document(replacement).toBsonDocument().get(ADDITIONAL_SOURCE),
            EVENT_MESSAGE, new Document(message).toBsonDocument()))
        .doesNotContainKey(SESSION_IDENTIFIER);
    assertThat(storedFields.get(EDIT_REVISION).asNumber().longValue())
        .as(EDIT_REVISION)
        .isEqualTo(1L);
  }

  @Test
  void shouldFindEventAtNewUid_whenReplacementChangesUidAndTimestamp()
      throws IOException, InterruptedException {
    JsonNode editable = json(EDITABLE_FIRST_EVENT);
    Map<String, Object> replacement = Document.parse(editable.get(DOCUMENT).stringValue());
    replacement.put(UID, REPLACEMENT_UID);
    replacement.put(EVENT_TIMESTAMP, new BsonDateTime(REPLACEMENT_TIMESTAMP.toEpochMilli()));
    HttpResponse<String> response = replace(FIRST_UID, 0, extendedJson(replacement));
    assertThat(response.statusCode()).as("%s", response.body()).isEqualTo(200);
    JsonNode updated = mapper.readTree(response.body());
    assertThat(tuple(updated.get(EVENT_TIMESTAMP).stringValue(), json(REPLACEMENT_EVENT)))
        .as("updated timestamp and document at the new UID")
        .isEqualTo(tuple(REPLACEMENT_TIMESTAMP.toString(), updated));
    assertThat(get(FIRST_EVENT).statusCode()).as("old UID HTTP status").isEqualTo(404);
  }

  @Test
  void shouldRejectReplacement_whenRevisionIsOutdated() throws IOException, InterruptedException {
    JsonNode editable = json(EDITABLE_FIRST_EVENT);
    Map<String, Object> draft = Document.parse(editable.get(DOCUMENT).stringValue());
    draft.put(ACCOUNT_NAME, "demo.revisado");
    HttpResponse<String> saved = replace(FIRST_UID, 0, extendedJson(draft));
    assertThat(saved.statusCode()).as("%s", saved.body()).isEqualTo(200);

    HttpResponse<String> stale = replace(FIRST_UID, 0, editable.get(DOCUMENT).stringValue());
    JsonNode latest = json(EDITABLE_FIRST_EVENT);
    assertThat(tuple(stale.statusCode(), mapper.readTree(stale.body()).get(CODE).stringValue()))
        .as("stale replacement status and error code")
        .isEqualTo(tuple(409, EDIT_CONFLICT));
    assertThat(tuple(
            latest.get(EXPECTED_REVISION).longValue(),
            Document.parse(latest.get(DOCUMENT).stringValue()).getString(ACCOUNT_NAME)))
        .as("latest revision and account after stale replacement")
        .isEqualTo(tuple(1L, "demo.revisado"));
  }

  @Test
  void shouldRejectReplacement_whenUidIsDuplicate()
      throws IOException, InterruptedException {
    final JsonNode original = json(FIRST_EVENT);
    JsonNode editable = json(EDITABLE_FIRST_EVENT);
    Map<String, Object> draft = Document.parse(editable.get(DOCUMENT).stringValue());
    draft.put(UID, "uid-2");
    HttpResponse<String> duplicate = replace(FIRST_UID, 0, extendedJson(draft));
    assertThat(duplicate.statusCode()).as("duplicate HTTP status").isEqualTo(409);
    assertThat(mapper.readTree(duplicate.body()).get(CODE).stringValue())
        .as(CODE)
        .isEqualTo("DUPLICATE_UID");
    assertThat(json(FIRST_EVENT)).as("document after duplicate UID").isEqualTo(original);
  }

  @Test
  void shouldRejectReplacement_whenDraftContainsTechnicalFields()
      throws IOException, InterruptedException {
    JsonNode original = json(FIRST_EVENT);
    JsonNode editable = json(EDITABLE_FIRST_EVENT);
    Map<String, Object> draft = Document.parse(editable.get(DOCUMENT).stringValue());
    for (String field : List.of(ID, EDIT_REVISION)) {
      draft.put(field, 123);
      assertThat(replace(FIRST_UID, 0, extendedJson(draft)).statusCode())
          .as("%s", field)
          .isEqualTo(400);
      draft.remove(field);
    }
    assertThat(json(FIRST_EVENT))
        .as("document after rejected technical fields")
        .isEqualTo(original);
  }

  @Test
  void shouldPreserveDocument_whenReplacementBodyIsMalformed()
      throws IOException, InterruptedException {
    JsonNode original = json(FIRST_EVENT);
    assertThat(replace(FIRST_UID, 0, "{").statusCode()).isEqualTo(400);
    assertThat(json(FIRST_EVENT)).as("document after malformed replacement").isEqualTo(original);
  }

  @Test
  void shouldReturnNotFound_whenOpeningMissingEditableEvent()
      throws IOException, InterruptedException {
    assertThat(get("/events/absent/editable").statusCode())
        .as("missing editable event")
        .isEqualTo(404);
  }

  @Test
  void shouldKeepQueriesWorking_whenEditedFieldsHaveLegacyTypes()
      throws IOException, InterruptedException {
    JsonNode editable = json(EDITABLE_FIRST_EVENT);
    Map<String, Object> draft = Document.parse(editable.get(DOCUMENT).stringValue());
    draft.put(EVENT_MESSAGE, "Mensaje de un formato anterior");
    draft.put(EVENT_TIMESTAMP, List.of(new BsonDateTime(FIRST_TIMESTAMP.toEpochMilli())));
    draft.put("event_priority", List.of("SOLO_ARREGLO", 42));

    HttpResponse<String> result = replace(FIRST_UID, 0, extendedJson(draft));
    assertThat(result.statusCode()).as("%s", result.body()).isEqualTo(200);
    JsonNode events = json("/events?q=uid-1");
    JsonNode event = events.get(ITEMS).get(0);
    JsonNode analytics = json(ANALYTICS_PATH);
    JsonNode catalogs = json("/catalogs");
    JsonNode timestamp = event.path("eventTimestamp");
    assertThat(tuple(
            event.get(UID).stringValue(), event.get(DESCRIPTION).stringValue(),
            timestamp.isNull() || timestamp.isMissingNode()))
        .as("search result UID, description, and missing timestamp")
        .isEqualTo(tuple(FIRST_UID, "", true));
    assertThat(tuple(
            analytics.get(UNDATED).intValue(),
            catalogs.get(PRIORITIES).valueStream().map(JsonNode::stringValue).toList()))
        .as("undated total and priority catalog")
        .isEqualTo(tuple(1, EXPECTED_PRIORITIES));
  }

  @Test
  void shouldRejectWithoutLeakingDetails_whenQueryParametersAreInvalid()
      throws IOException, InterruptedException {
    for (String path :
        List.of(
            "/events?size=101",
            "/events?page=-1",
            "/events?from=invalid",
            "/events?sort=" + encode("$where"),
            "/events?direction=drop",
            "/events?page=abc",
            "/events?q=" + "a".repeat(121),
            "/events?from=2026-11-14T00:00:00Z&to=2026-11-13T00:00:00Z")) {
      HttpResponse<String> response = get(path);
      assertThat(response.statusCode()).as("%s", path).isEqualTo(400);
      assertThat(response.body())
          .as("public error for %s", path)
          .doesNotContain("stackTrace", "mongodb://");
    }
  }

  @Test
  void shouldReturnCatalogsAndHealth_whenMongoContainsEvents()
      throws IOException, InterruptedException {
    JsonNode catalogs = json("/catalogs");
    assertThat(catalogs.get(APPLICATIONS).valueStream().map(JsonNode::stringValue))
        .as("application catalog")
        .containsExactly(B3QX, TAPP);
    assertThat(catalogs.get(PRIORITIES).valueStream().map(JsonNode::stringValue))
        .as("priority catalog")
        .containsExactlyElementsOf(EXPECTED_PRIORITIES);
    assertThat(json("/health").get("status").stringValue()).as("status").isEqualTo("UP");
  }

  @Test
  void shouldReturnEmptyResultsAndZeroSummary_whenNoEventMatches()
      throws IOException, InterruptedException {
    assertThat(json("/events?application=UNKNOWN").get(ITEMS))
        .as("empty event results")
        .isEqualTo(mapper.createArrayNode());
    JsonNode summary = json("/summary?application=UNKNOWN");
    assertThat(summary.isObject()).as("summary object").isTrue();
    assertThat(summary.valueStream().mapToInt(value -> value.numberValue().intValue()).toArray())
        .as("empty summary values")
        .containsOnly(0);
  }

  @Test
  void shouldServeAngular_whenRootIsRequested() throws IOException, InterruptedException {
    HttpResponse<String> response =
        http.send(
            HttpRequest.newBuilder(URI.create(base() + "/")).GET().build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(response.statusCode()).as("response HTTP status").isEqualTo(200);
    assertThat(response.body()).as("Angular root and script").contains("<app-root>", "main-");
  }

  @Test
  void shouldCountAllEvents_whenAnalyticsIsRequestedAlongsidePaginatedResults()
      throws IOException, InterruptedException {
    assertThat(json("/events?size=1").get(ITEMS).size()).as("event page size").isOne();
    JsonNode analytics = json(ANALYTICS_PATH);
    assertThat(analytics.get(SUMMARY).get(TOTAL).intValue()).as(TOTAL).isEqualTo(4);
    for (String dimension : ANALYTICS_DIMENSIONS) {
      int count = analytics.get(dimension).valueStream()
          .mapToInt(row -> row.get(COUNT).intValue())
          .sum();
      assertThat(count).as("total for %s", dimension).isEqualTo(4);
    }
  }

  @Test
  void shouldGroupEventsByLocalTime_whenAnalyticsUsesLimaTimezone()
      throws IOException, InterruptedException {
    JsonNode analytics = json(ANALYTICS_PATH);
    JsonNode daily = analytics.get(DAILY);
    assertThat(daily.valueStream()
            .map(row -> tuple(row.get(KEY).stringValue(), row.get(COUNT).intValue())))
        .as("Lima day labels and counts")
        .containsExactly(tuple(PREVIOUS_LIMA_DAY, 2), tuple(LIMA_DAY, 2));
    JsonNode hours = analytics.get(HOURS);
    assertThat(hours.valueStream()
            .map(row -> tuple(row.get(KEY).stringValue(), row.get(COUNT).intValue())))
        .as("Lima hour labels and counts")
        .containsExactly(tuple("11", 3), tuple("19", 1));
    assertThat(tuple(
            analytics.get("timezone").stringValue(), analytics.get(RANGE_START).stringValue(),
            analytics.get(RANGE_END).stringValue()))
        .as("analytics timezone, range start, and range end")
        .isEqualTo(tuple(LIMA, PREVIOUS_LIMA_DAY, LIMA_DAY));
  }

  @Test
  void shouldFilterAnalyticsLikeEventList_whenMultipleFiltersAreProvided()
      throws IOException, InterruptedException {
    JsonNode analytics =
        json(
            "/analytics?application=TAPP&priority=HIGH&q=OP-001"
                + "&from=2026-11-13T05:00:00Z&to=2026-11-14T05:00:00Z");
    assertThat(tuple(
            analytics.get(SUMMARY).get(TOTAL).intValue(), analytics.get(RANGE_START).stringValue(),
            analytics.get(RANGE_END).stringValue()))
        .as("filtered total, range start, and range end")
        .isEqualTo(tuple(1, LIMA_DAY, LIMA_DAY));
    assertThat(analytics.get(APPLICATIONS))
        .as("filtered application buckets")
        .containsExactly(mapper.valueToTree(Map.of(KEY, TAPP, COUNT, 1)));
    assertThat(analytics.get(PRIORITIES))
        .as("filtered priority buckets")
        .containsExactly(mapper.valueToTree(Map.of(KEY, HIGH, COUNT, 1)));
  }

  @Test
  void shouldCountUnknownBuckets_whenEventsLackCategoryValuesOrBsonDates()
      throws IOException, InterruptedException {
    mongo
        .getCollection(COLLECTION)
        .insertMany(
            List.of(
                new Document(UID, UNDATED),
                new Document(UID, "legacy-date")
                    .append(EVENT_TIMESTAMP, FIRST_TIMESTAMP.toString())));
    JsonNode analytics = json(ANALYTICS_PATH);
    int dated = analytics.get(DAILY).valueStream().mapToInt(row -> row.get(COUNT).intValue()).sum();
    assertThat(tuple(
            analytics.get(SUMMARY).get(TOTAL).intValue(), analytics.get(UNDATED).intValue(), dated))
        .as("total, undated, and dated events")
        .isEqualTo(tuple(6, 2, 4));
    for (String dimension : List.of(APPLICATIONS, PRIORITIES, ACTIONS)) {
      JsonNode groups = analytics.get(dimension);
      int count = groups.valueStream().mapToInt(row -> row.get(COUNT).intValue()).sum();
      JsonNode unknown = groups.valueStream()
          .filter(row -> "Sin dato".equals(row.get(KEY).stringValue()))
          .findFirst()
          .orElseThrow();
      assertThat(tuple(count, unknown.get(COUNT).intValue()))
          .as("total and unknown bucket for %s", dimension)
          .isEqualTo(tuple(6, 2));
    }
  }

  @Test
  void shouldHandleEmptyResultsAndInvalidDates_whenAnalyticsIsFiltered()
      throws IOException, InterruptedException {
    JsonNode analytics = json("/analytics?application=UNKNOWN");
    assertThat(analytics.get(SUMMARY).get(TOTAL).numberValue().intValue()).as(TOTAL).isZero();
    for (String dimension : ANALYTICS_DIMENSIONS) {
      assertThat(analytics.get(dimension))
          .as("empty dimension %s", dimension)
          .isEqualTo(mapper.createArrayNode());
    }
    int invalidDate = get("/analytics?from=not-a-date").statusCode();
    int invertedDates = get("/analytics?from=2026-11-14T00:00:00Z&to=2026-11-13T00:00:00Z")
        .statusCode();
    assertThat(tuple(invalidDate, invertedDates)).as("invalid date and inverted range statuses")
        .isEqualTo(tuple(400, 400));
  }

  @Test
  void shouldRejectWrites_whenPostingToQueryEndpoint() throws IOException, InterruptedException {
    HttpResponse<String> response =
        http.send(
            HttpRequest.newBuilder(URI.create(base() + API_ROOT + EVENTS_PATH))
                .header("Content-Type", JSON_CONTENT_TYPE)
                .POST(HttpRequest.BodyPublishers.ofString("{}"))
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(response.statusCode()).as("response HTTP status").isEqualTo(405);
    assertThat(mongo.getCollection(COLLECTION).countDocuments())
        .as("unchanged event count")
        .isEqualTo(4);
  }

  private JsonNode json(String path) throws IOException, InterruptedException {
    HttpResponse<String> response = get(path);
    assertThat(response.statusCode()).as("%s", response.body()).isEqualTo(200);
    return mapper.readTree(response.body());
  }

  private HttpResponse<String> patchFirstEvent() throws IOException, InterruptedException {
    return patch(
        FIRST_UID,
        new Document(EXPECTED_REVISION, 0)
            .append("accountName", "demo.corregido")
            .append("sessionIdentifier", "")
            .append("priority", LOW)
            .append(DESCRIPTION, "Operación corregida"));
  }

  private void seedLargeSequence() {
    mongo.getCollection(COLLECTION).updateOne(
        new Document(UID, FIRST_UID), new Document("$set", new Document(SEQUENCE, LARGE_SEQUENCE)));
  }

  private HttpResponse<String> get(String path) throws IOException, InterruptedException {
    return http.send(
        HttpRequest.newBuilder(URI.create(base() + API_ROOT + path))
            .timeout(Duration.ofSeconds(15))
            .GET()
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }

  private HttpResponse<String> patch(String uid, Map<String, Object> changes)
      throws IOException, InterruptedException {
    return http.send(
        HttpRequest.newBuilder(URI.create(base() + API_ROOT + EVENTS_PATH + "/" + uid))
            .header("Content-Type", JSON_CONTENT_TYPE)
            .timeout(Duration.ofSeconds(15))
            .method("PATCH", HttpRequest.BodyPublishers.ofString(new Document(changes).toJson()))
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }

  private HttpResponse<String> replace(String uid, long revision, String replacement)
      throws IOException, InterruptedException {
    String request =
        new Document(EXPECTED_REVISION, revision).append(DOCUMENT, replacement).toJson();
    return http.send(
        HttpRequest.newBuilder(URI.create(base() + API_ROOT + EVENTS_PATH + "/" + uid))
            .header("Content-Type", JSON_CONTENT_TYPE)
            .timeout(Duration.ofSeconds(15))
            .PUT(HttpRequest.BodyPublishers.ofString(request))
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }

  private String base() {
    return "http://localhost:" + environment.getProperty("local.server.port");
  }

  private static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }

  private static String extendedJson(Map<String, Object> fields) {
    return new Document(fields).toJson(EXTENDED_JSON);
  }

  private static Map<String, Object> event(
      int id, String app, String priority, String user, Instant timestamp) {
    Map<String, Object> header =
        new Document("nullable", null)
            .append("dynamic", List.of(new Document(VALUE, "kept")))
            .append(
                PAYLOAD_DETAIL,
                List.of(new Document(KEY, "amount").append(VALUE, "150.00")));
    Map<String, Object> message =
        new Document(APP_CODE, app)
            .append("app_operation_description", "Operación de prueba")
            .append("operation_number", "OP-%03d".formatted(id))
            .append("number_id", "DOC-%03d".formatted(id))
            .append(CHANNEL_HEADER, header);
    return new Document(ID, new ObjectId("%024x".formatted(id)))
        .append(UID, "uid-" + id)
        .append(ACCOUNT_NAME, user)
        .append(EVENT_MESSAGE, message)
        .append("event_priority", priority)
        .append("audit_action", "EXECUTE")
        .append("event_category", "TERMINATED")
        .append("event_type", "INFORMATION")
        .append("event_log_classification", "AUDIT_LOG")
        .append(SESSION_IDENTIFIER, "session-%03d".formatted(id))
        .append(EVENT_TIMESTAMP, new BsonDateTime(timestamp.toEpochMilli()))
        .append(LOG_TIMESTAMP, new BsonDateTime(timestamp.toEpochMilli()));
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class FrozenTime {
    @Bean
    @Primary
    Clock fixedClock() {
      return Clock.fixed(Instant.parse("2026-11-13T20:00:00Z"), ZoneId.of(LIMA));
    }
  }
}
