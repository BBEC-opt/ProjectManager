package com.projectmanager.common;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Function;

public final class Pages {
  public record Page<T>(List<T> items, String nextCursor) {}

  public static int limit(Integer value) {
    int n = value == null ? 20 : value;
    if (n < 1 || n > 100) throw ApiException.invalid("limit", "每页数量为 1 至 100");
    return n;
  }

  public static UUID cursor(String value) {
    if (value == null || value.isBlank()) return new UUID(0, 0);
    try {
      return UUID.fromString(
          new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8));
    } catch (IllegalArgumentException e) {
      throw ApiException.invalid("cursor", "无效的分页游标");
    }
  }

  public static <T extends BaseEntity, R> Page<R> page(
      List<T> rows, int limit, Function<T, R> mapper) {
    boolean more = rows.size() > limit;
    List<T> selected = rows.subList(0, Math.min(limit, rows.size()));
    String next =
        more
            ? Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(
                    selected
                        .get(selected.size() - 1)
                        .id
                        .toString()
                        .getBytes(StandardCharsets.UTF_8))
            : null;
    return new Page<>(selected.stream().map(mapper).toList(), next);
  }
}
