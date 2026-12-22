package com.projectmanager.common;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.*;
import java.util.*;

public final class Input {
  private Input() {}

  public static void fields(JsonNode n, String... allowed) {
    if (n == null || !n.isObject()) throw ApiException.invalid("body", "需要 JSON 对象");
    Set<String> keys = new HashSet<>(Arrays.asList(allowed));
    n.fieldNames()
        .forEachRemaining(
            k -> {
              if (!keys.contains(k)) throw ApiException.invalid(k, "不允许修改此字段");
            });
  }

  public static String text(JsonNode n, String key, boolean required, int max) {
    JsonNode v = n.get(key);
    if (v == null || v.isNull()) {
      if (required) throw ApiException.invalid(key, "此字段必填");
      return null;
    }
    if (!v.isTextual()) throw ApiException.invalid(key, "需要文本");
    String s = v.asText().trim();
    if ((required && s.isBlank()) || s.length() > max)
      throw ApiException.invalid(key, "文本为空或超过长度限制 " + max);
    return s;
  }

  public static String choice(JsonNode n, String key, String... options) {
    String value = text(n, key, true, 50);
    if (!Arrays.asList(options).contains(value)) throw ApiException.invalid(key, "无效的选项");
    return value;
  }

  public static long version(JsonNode n) {
    if (!n.has("version")
        || !n.get("version").canConvertToLong()
        || !n.get("version").isIntegralNumber()
        || n.get("version").asLong() < 0) throw ApiException.invalid("version", "需要非负版本号");
    return n.get("version").asLong();
  }

  public static void version(BaseEntity e, JsonNode n) {
    if (e.version != version(n)) throw new ApiException(409, "VERSION_CONFLICT", "内容已更新，请刷新并核对草稿");
  }

  public static UUID uuid(JsonNode n, String key) {
    try {
      return UUID.fromString(text(n, key, true, 36));
    } catch (IllegalArgumentException e) {
      throw ApiException.invalid(key, "无效的标识");
    }
  }

  public static LocalDate date(JsonNode n, String key) {
    String v = text(n, key, false, 10);
    if (v == null) return null;
    try {
      return LocalDate.parse(v);
    } catch (DateTimeException e) {
      throw ApiException.invalid(key, "请输入有效日期");
    }
  }

  public static void dates(LocalDate start, LocalDate end) {
    if (start != null && end != null && end.isBefore(start))
      throw ApiException.invalid("endDate", "结束日期不能早于开始日期");
  }

  public static String timezone(JsonNode n) {
    String v = text(n, "timezone", true, 80);
    if (!ZoneId.getAvailableZoneIds().contains(v))
      throw ApiException.invalid("timezone", "请选择 IANA 时区");
    return v;
  }
}
