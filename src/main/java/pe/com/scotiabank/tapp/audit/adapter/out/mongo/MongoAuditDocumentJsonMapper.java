package pe.com.scotiabank.tapp.audit.adapter.out.mongo;

import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bson.types.Decimal128;
import org.bson.types.ObjectId;

final class MongoAuditDocumentJsonMapper {
  private MongoAuditDocumentJsonMapper() {}

  static Map<String, Object> from(Map<String, ?> document) {
    Map<String, Object> output = new LinkedHashMap<>();
    document.forEach((key, value) -> output.put(key, normalize(value)));
    return output;
  }

  private static Object normalize(Object value) {
    if (value instanceof ObjectId id) {
      return id.toHexString();
    }
    if (value instanceof Date date) {
      return date.toInstant().toString();
    }
    if (value instanceof Decimal128 decimal) {
      return decimal.toString();
    }
    if (value instanceof Map<?, ?> map) {
      Map<String, Object> output = new LinkedHashMap<>();
      map.forEach((key, item) -> output.put(key.toString(), normalize(item)));
      return output;
    }
    if (value instanceof List<?> list) {
      return list.stream().map(MongoAuditDocumentJsonMapper::normalize).toList();
    }
    if (value instanceof byte[] bytes) {
      return Base64.getEncoder().encodeToString(bytes);
    }
    return value;
  }
}
