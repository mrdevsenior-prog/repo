package pe.com.scotiabank.tapp.audit.adapter.out.mongo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;

import com.mongodb.Function;
import com.mongodb.MongoException;
import com.mongodb.client.AggregateIterable;
import com.mongodb.client.DistinctIterable;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.MongoIterable;
import com.mongodb.client.model.CountOptions;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.bson.BsonDateTime;
import org.bson.BsonDocument;
import org.bson.BsonRegularExpression;
import org.bson.BsonString;
import org.bson.BsonValue;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.Decimal128;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.data.mongodb.core.MongoTemplate;
import pe.com.scotiabank.tapp.audit.domain.AuditAnalytics;
import pe.com.scotiabank.tapp.audit.domain.AuditCatalogs;
import pe.com.scotiabank.tapp.audit.domain.AuditEvent;
import pe.com.scotiabank.tapp.audit.domain.AuditPage;
import pe.com.scotiabank.tapp.audit.domain.AuditSearch;
import pe.com.scotiabank.tapp.audit.domain.AuditSummary;

@SuppressWarnings({"unchecked", "rawtypes"})
class MongoAuditQueryAdapterUnitTest {
  private static final String COLLECTION = "events";
  private static final String EVENT_TIMESTAMP = "event_timestamp";
  private static final String ID_FIELD = "_id";
  private static final String DESCENDING = "desc";
  private static final String APPLICATION = "TAPP";
  private static final String PRIORITY = "HIGH";
  private static final String ACTION = "READ";
  private static final String LIMA = "America/Lima";
  private static final String EVENT_PRIORITY = "event_priority";
  private static final String APP_CODE = "event_message.app_code";
  private static final String FACET_VALUE = "value";
  private static final Instant RANGE_START = Instant.parse("2026-11-01T05:00:00Z");
  private static final Instant RANGE_END = Instant.parse("2026-11-14T05:00:00Z");

  private final MongoTemplate mongo = Mockito.mock(MongoTemplate.class);
  private final MongoCollection<Bson> collection = Mockito.mock(MongoCollection.class);
  private final FindIterable<Bson> find = Mockito.mock(FindIterable.class, Mockito.RETURNS_SELF);
  private final AggregateIterable<Bson> aggregate =
      Mockito.mock(AggregateIterable.class, Mockito.RETURNS_SELF);
  private final List<Bson> rows = new ArrayList<>();
  private final Clock clock = Clock.fixed(Instant.parse("2026-11-13T20:00:00Z"), ZoneId.of(LIMA));
  private final MongoAuditQueryAdapter adapter =
      new MongoAuditQueryAdapter(mongo, COLLECTION, clock);
  private Bson aggregateResult;

  @BeforeEach
  void storageDoubles() {
    Mockito.doReturn(collection).when(mongo).getCollection(COLLECTION);
    Mockito.when(collection.countDocuments(any(Bson.class), any(CountOptions.class)))
        .thenAnswer(invocation -> rows.stream().count());
    Mockito.when(collection.find(any(Bson.class))).thenReturn(find);
    Mockito.when(find.first()).thenAnswer(invocation -> rows.isEmpty() ? null : rows.getFirst());
    Mockito.when(find.map(any(Function.class)))
        .thenAnswer(
            invocation -> {
              Function<Bson, AuditEvent> mapping = invocation.getArgument(0);
              MongoIterable<AuditEvent> mapped = Mockito.mock(MongoIterable.class);
              Mockito.when(mapped.into(any(Collection.class)))
                  .thenAnswer(
                      into -> {
                        Collection<AuditEvent> output = into.getArgument(0);
                        rows.forEach(row -> output.add(mapping.apply(row)));
                        return output;
                      });
              return mapped;
            });
    Mockito.when(collection.aggregate(anyList())).thenReturn(aggregate);
    Mockito.when(aggregate.first()).thenAnswer(invocation -> aggregateResult);
  }

  @Test
  void shouldProjectStoredEvent_whenSearchingMatchingRows() {
    Instant timestamp = Instant.parse("2026-11-13T16:00:00Z");
    rows.add(
        Document.parse("""
            {"event_timestamp":{"$date":"%s"}}
            """.formatted(timestamp))
            .append("uid", "u1")
            .append("account_name", "user")
            .append("audit_action", ACTION)
            .append("event_category", "DONE")
            .append(EVENT_PRIORITY, PRIORITY)
            .append("event_type", "INFO")
            .append(
                "event_message",
                new Document("app_code", APPLICATION)
                    .append("operation_number", "OP-1")
                    .append("app_operation_description", "Consulta")));
    AuditPage page = adapter.search(search("", "", "", null, null, DESCENDING));

    AuditEvent expected = new AuditEvent(
        "u1", "user", APPLICATION, "OP-1", ACTION, "DONE", PRIORITY, "INFO", timestamp, "Consulta");
    assertThat(page).as("total count and single projected event")
        .extracting(AuditPage::total, AuditPage::items).containsExactly(1L, List.of(expected));
    ArgumentCaptor<Bson> projection = ArgumentCaptor.forClass(Bson.class);
    Mockito.verify(find).projection(projection.capture());
    assertThat(projection.getValue().toBsonDocument()
        .getInt32("event_message.operation_number").getValue())
        .as("inclusion of the operation number in the field projection").isEqualTo(1);
  }

  @Test
  void shouldApplyPageSizeOffsetAndTimeout_whenSearchingEvents() {
    adapter.search(search("", "", "", null, null, DESCENDING));

    Mockito.verify(find).skip(20);
    Mockito.verify(find).limit(10);
    Mockito.verify(find).maxTime(5, TimeUnit.SECONDS);
  }

  @ParameterizedTest
  @CsvSource({"asc, 1", "desc, -1"})
  void shouldSortByTimestampAndBreakTiesById_whenSortDirectionIsProvided(
      String order, int direction) {
    adapter.search(search("", "", "", null, null, order));

    Mockito.verify(find).sort(new Document(EVENT_TIMESTAMP, direction).append(ID_FIELD, direction));
  }

  @Test
  void shouldMapSupportedTimestampsAndDefaults_whenStoredFieldsAreMissingOrLegacy() {
    rows.add(new Document());
    rows.add(new Document(EVENT_TIMESTAMP, Instant.EPOCH));
    rows.add(
        new Document(EVENT_TIMESTAMP, "legacy-date")
            .append("account_name", 123)
            .append("event_message", "Mensaje conservado como texto"));
    AuditPage page = adapter.search(search("", "", "", null, null, DESCENDING));

    assertThat(page.items()).as("timestamps including missing, instant and unsupported text")
        .extracting(AuditEvent::eventTimestamp).containsExactly(null, Instant.EPOCH, null);
    assertThat(page.items().getFirst().description())
        .as("description of the empty event").isEmpty();
    assertThat(page.items().get(2)).as("description and account name of the legacy event")
        .extracting(AuditEvent::description, AuditEvent::accountName).containsExactly("", "123");
  }

  @Test
  void shouldQuoteTextAndMatchCaseInsensitively_whenSearchIncludesOtherFilters() {
    adapter.search(search(".*[x]", APPLICATION, PRIORITY, RANGE_START, RANGE_END, DESCENDING));
    ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
    Mockito.verify(collection).find(filter.capture());

    List<BsonValue> conditions = filter.getValue().toBsonDocument().getArray("$and");
    assertThat(conditions).as("combined filters").hasSize(5);
    List<BsonValue> fields = conditions.getFirst().asDocument().getArray("$or");
    assertThat(fields).as("six searchable fields and quoted case-insensitive UID pattern")
        .hasSize(6).first().extracting(field -> field.asDocument().getRegularExpression("uid"))
        .isEqualTo(new BsonRegularExpression("\\Q.*[x]\\E", "i"));
  }

  @Test
  void shouldCombineApplicationPriorityAndDateRange_whenStructuredFiltersAreProvided() {
    adapter.search(search(".*[x]", APPLICATION, PRIORITY, RANGE_START, RANGE_END, DESCENDING));
    ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
    Mockito.verify(collection).find(filter.capture());

    List<BsonValue> conditions = filter.getValue().toBsonDocument().getArray("$and");
    assertThat(conditions.subList(1, conditions.size()))
        .as("equality filters and inclusive start plus exclusive end")
        .containsExactly(new BsonDocument(APP_CODE, new BsonString(APPLICATION)),
            new BsonDocument(EVENT_PRIORITY, new BsonString(PRIORITY)),
            new BsonDocument(EVENT_TIMESTAMP,
                new BsonDocument("$gte", new BsonDateTime(RANGE_START.toEpochMilli()))),
            new BsonDocument(EVENT_TIMESTAMP,
                new BsonDocument("$lt", new BsonDateTime(RANGE_END.toEpochMilli()))));
  }

  @Test
  void shouldSendEmptyFilter_whenNoFiltersAreRequested() {
    adapter.search(search("", "", "", null, null, DESCENDING));
    ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
    Mockito.verify(collection).find(filter.capture());

    assertThat(filter.getValue().toBsonDocument()).as("unfiltered MongoDB query").isEmpty();
  }

  @Test
  void shouldConvertBsonRecursivelyWithoutMutation_whenReadingCompleteDocument() {
    ObjectId id = new ObjectId("000000000000000000000001");
    Map<String, Object> nested = new Document("amount", Decimal128.parse("12.50"))
        .append("nullable", null);
    rows.add(
        Document.parse("""
            {"at":{"$date":"1970-01-01T00:00:00Z"}}
            """)
            .append(ID_FIELD, id)
            .append("binary", new byte[] {1, 2, 3})
            .append("map", nested)
            .append("list", Arrays.asList(nested, false, 0, "", null)));

    Map<String, Object> result = adapter.findByUid("u1").orElseThrow();
    Map<String, Object> convertedNested = new LinkedHashMap<>();
    convertedNested.put("amount", "12.50");
    convertedNested.put("nullable", null);
    assertThat(result).as("complete detail with ObjectId, date, binary and list conversions")
        .containsEntry(ID_FIELD, id.toHexString())
        .containsEntry("at", "1970-01-01T00:00:00Z")
        .containsEntry("binary", "AQID")
        .containsEntry("map", convertedNested)
        .containsEntry("list", Arrays.asList(convertedNested, false, 0, "", null));
    assertThat(nested.get("amount")).as("original nested BSON decimal type")
        .isInstanceOf(Decimal128.class);
    Mockito.verify(find).maxTime(5, TimeUnit.SECONDS);
  }

  @Test
  void shouldReturnEmptyOptional_whenUidDoesNotExist() {
    assertThat(adapter.findByUid("missing")).as("unknown audit event").isEmpty();
  }

  @Test
  void shouldAggregateTotalsUsingLimaCalendarDay_whenSummarizingEvents() {
    aggregateResult = new Document(summaryFacets());

    assertThat(adapter.summarize(search("", "", "", null, null, DESCENDING)))
        .as("summary of all rows").isEqualTo(new AuditSummary(7, 2, 3, 4));
    BsonValue today = pipeline().get(1).toBsonDocument().getDocument("$facet")
        .getArray("today").getFirst().asDocument().getDocument("$match")
        .getDocument(EVENT_TIMESTAMP);
    BsonDateTime start = new BsonDateTime(Instant.parse("2026-11-13T05:00:00Z").toEpochMilli());
    BsonDateTime end = new BsonDateTime(Instant.parse("2026-11-14T05:00:00Z").toEpochMilli());
    assertThat(today.asDocument()).as("inclusive start and exclusive end of the Lima calendar day")
        .containsEntry("$gte", start).containsEntry("$lt", end);
  }

  @Test
  void shouldSetDatabaseTimeLimit_whenSummarizingEvents() {
    adapter.summarize(search("", "", "", null, null, DESCENDING));

    Mockito.verify(aggregate).maxTime(5, TimeUnit.SECONDS);
  }

  @Test
  void shouldReturnZeroCounts_whenSummaryFacetsAreEmptyOrAbsent() {
    AuditSearch criteria = search("", "", "", null, null, DESCENDING);
    AuditSummary expected = new AuditSummary(0, 0, 0, 0);

    assertThat(adapter.summarize(criteria)).as("absent facets").isEqualTo(expected);
    aggregateResult = new Document("total", List.of());
    assertThat(adapter.summarize(criteria)).as("empty total facet").isEqualTo(expected);
  }

  @Test
  void shouldComputeSeriesAndActualDateRange_whenAnalyticsFacetsHaveData() {
    aggregateResult =
        new Document(summaryFacets())
            .append("daily", List.of(bucket("2026-11-10", 3), bucket("2026-11-12", 4)))
            .append("applications", List.of(bucket(APPLICATION, 7)))
            .append("priorities", List.of(bucket(PRIORITY, 3)))
            .append("actions", List.of(bucket(ACTION, 7)))
            .append("hours", List.of(bucket("11", 7)));

    AuditAnalytics result = adapter.analytics(search("", "", "", null, null, DESCENDING));

    assertThat(result).as("analytics summary, date range and generation metadata")
        .extracting(AuditAnalytics::summary, AuditAnalytics::rangeStart, AuditAnalytics::rangeEnd,
            AuditAnalytics::generatedAt, AuditAnalytics::timezone)
        .containsExactly(new AuditSummary(7, 2, 3, 4), "2026-11-10", "2026-11-12",
            clock.instant(), LIMA);
    assertThat(result.daily().stream().mapToLong(AuditAnalytics.Bucket::count).sum())
        .as("total across daily buckets").isEqualTo(7);
    assertThat(
        List.of(result.applications(), result.priorities(), result.actions(), result.hours()))
        .as("application, priority, action and hour categories")
        .extracting(series -> series.getFirst().key())
        .containsExactly(APPLICATION, PRIORITY, ACTION, "11");
  }

  @Test
  void shouldGroupAnalyticsByLimaCalendarDate_whenBuildingDailyFacet() {
    adapter.analytics(search("", "", "", null, null, DESCENDING));

    BsonValue grouping = pipeline().get(1).toBsonDocument().getDocument("$facet")
        .getArray("daily").get(1).asDocument().getDocument("$group")
        .getDocument(ID_FIELD).getDocument("$dateToString");
    assertThat(grouping.asDocument()).as("date grouping timezone and output format")
        .containsEntry("timezone", new BsonString(LIMA))
        .containsEntry("format", new BsonString("%Y-%m-%d"));
  }

  @Test
  void shouldUseDefaultRange_whenAnalyticsFacetsAreAbsent() {
    AuditAnalytics absent = adapter.analytics(search("", "", "", null, null, DESCENDING));
    assertThat(absent).as("default range for absent facets")
        .extracting(AuditAnalytics::rangeStart, AuditAnalytics::rangeEnd)
        .containsExactly("2026-11-07", "2026-11-13");
    assertThat(absent.daily()).as("absent daily facet").isEmpty();
  }

  @Test
  void shouldUseDefaultLabelAndCountUndatedRows_whenAnalyticsFacetsAreIncomplete() {
    aggregateResult =
        new Document("daily", List.of())
            .append("priorities", List.of(bucket(null, 1)))
            .append("undated", List.of(new Document(FACET_VALUE, 2)));
    AuditAnalytics result = adapter.analytics(search("", "", "", null, null, DESCENDING));
    assertThat(result).as("undated rows and missing application facet")
        .extracting(AuditAnalytics::undated, AuditAnalytics::applications)
        .containsExactly(2L, List.of());
    assertThat(result.priorities()).as("display label for an absent priority")
        .extracting(AuditAnalytics.Bucket::key).containsExactly("Sin dato");
  }

  @Test
  void shouldUseRequestedRangeWithExclusiveMidnight_whenDatesAreSupplied() {
    AuditAnalytics result = adapter.analytics(
        search("", "", "", RANGE_START, RANGE_END, DESCENDING));

    assertThat(result).as("requested inclusive dates displayed by analytics")
        .extracting(AuditAnalytics::rangeStart, AuditAnalytics::rangeEnd)
        .containsExactly("2026-11-01", "2026-11-13");
  }

  @Test
  void shouldSortValuesAndRemoveBlanks_whenLoadingCatalogs() {
    stubDistinct(APP_CODE, List.of(APPLICATION, "", " ", "B3QX"));
    stubDistinct(EVENT_PRIORITY, List.of("NORMAL", PRIORITY, ""));
    AuditCatalogs result = adapter.catalogs();

    assertThat(result.applications()).as("distinct sorted applications without blanks")
        .containsExactly("B3QX", APPLICATION);
    assertThat(result.priorities()).as("distinct sorted priorities without blanks")
        .containsExactly(PRIORITY, "NORMAL");
  }

  @Test
  void shouldSendPingCommand_whenCheckingDatabaseConnection() {
    MongoDatabase database = Mockito.mock(MongoDatabase.class);
    Mockito.when(mongo.getDb()).thenReturn(database);

    adapter.checkConnection();

    Mockito.verify(database).runCommand(new Document("ping", 1));
  }

  @Test
  void shouldPropagateStorageFailure_whenDetailLookupFails() {
    MongoException failure = new MongoException("offline");
    Mockito.when(collection.find(any(Bson.class))).thenThrow(failure);

    assertThatThrownBy(() -> adapter.findByUid("u1"))
        .as("MongoDB lookup failure").isSameAs(failure);
  }

  private void stubDistinct(String field, List<String> values) {
    DistinctIterable<String> iterable = Mockito.mock(DistinctIterable.class, Mockito.RETURNS_SELF);
    Mockito.when(collection.distinct(
        ArgumentMatchers.eq(field), any(Bson.class), ArgumentMatchers.eq(String.class)))
        .thenReturn(iterable);
    Mockito.when(iterable.into(any(Collection.class)))
        .thenAnswer(
            invocation -> {
              Collection<String> output = invocation.getArgument(0);
              output.addAll(values);
              return output;
            });
  }

  private List<? extends Bson> pipeline() {
    ArgumentCaptor<List<? extends Bson>> capture = ArgumentCaptor.captor();
    Mockito.verify(collection).aggregate(capture.capture());
    return capture.getValue();
  }

  private static Map<String, Object> summaryFacets() {
    return Map.of("total", List.of(new Document(FACET_VALUE, 7)),
        "applications", List.of(new Document(FACET_VALUE, 2)),
        "applicationCount", List.of(new Document(FACET_VALUE, 2)),
        "highPriority", List.of(new Document(FACET_VALUE, 3)),
        "today", List.of(new Document(FACET_VALUE, 4)));
  }

  private static Bson bucket(String key, long count) {
    return new Document(ID_FIELD, key).append("count", count);
  }

  private static AuditSearch search(
      String q, String app, String priority, Instant from, Instant to, String order) {
    return new AuditSearch(q, app, priority, from, to, 2, 10, "timestamp", order);
  }
}
