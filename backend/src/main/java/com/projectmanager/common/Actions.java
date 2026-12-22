package com.projectmanager.common;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.projectmanager.identity.Account;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Actions {
  private final Store db;
  private final ObjectMapper json;
  private final Policy policy;

  public Actions(Store db, ObjectMapper json, Policy policy) {
    this.db = db;
    this.json = json;
    this.policy = policy;
  }

  public static String hash(String value) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private JsonNode canonical(JsonNode n) {
    if (n.isObject()) {
      ObjectNode o = json.createObjectNode();
      TreeSet<String> keys = new TreeSet<>();
      n.fieldNames().forEachRemaining(keys::add);
      keys.forEach(k -> o.set(k, canonical(n.get(k))));
      return o;
    }
    if (n.isArray()) {
      var a = json.createArrayNode();
      n.forEach(v -> a.add(canonical(v)));
      return a;
    }
    return n;
  }

  @Transactional
  public JsonNode run(
      UUID actor, String scope, String key, JsonNode body, Runnable authorize, Supplier<?> action) {
    if (key == null || key.isBlank() || key.length() > 128)
      throw ApiException.invalid("Idempotency-Key", "创建及动作请求需要 1 至 128 字符的幂等键");
    db.lock(Account.class, actor);
    policy.account(actor);
    authorize.run();
    String hash = hash(canonical(body).toString());
    IdempotencyRecord old =
        db.one(
                IdempotencyRecord.class,
                "select i from IdempotencyRecord i where i.actorId=:a and i.scope=:s and"
                    + " i.requestKey=:k",
                "a",
                actor,
                "s",
                scope,
                "k",
                key)
            .orElse(null);
    if (old != null && old.expiresAt.isAfter(Instant.now())) {
      if (!old.requestHash.equals(hash))
        throw new ApiException(409, "IDEMPOTENCY_CONFLICT", "此幂等键已用于不同的请求内容");
      JsonNode cached;
      try {
        cached = json.readTree(old.response);
      } catch (Exception e) {
        throw new IllegalStateException(e);
      }
      if (scope.equals("/workspaces"))
        policy.workspace(actor, UUID.fromString(cached.path("id").asText()), false, false);
      if (scope.matches("/workspaces/[^/]+/projects"))
        policy.project(actor, UUID.fromString(cached.path("id").asText()), false, false, true);
      return cached;
    }
    if (old != null) {
      db.em().remove(old);
      db.flush();
    }
    JsonNode result = json.valueToTree(action.get());
    db.flush();
    JsonNode persisted = result.deepCopy();
    // Invitation secrets are never persisted, including in the idempotency cache.
    if (persisted.isObject()) {
      ((ObjectNode) persisted).remove(List.of("token", "invitationUrl"));
    }
    IdempotencyRecord record = new IdempotencyRecord();
    record.actorId = actor;
    record.scope = scope;
    record.requestKey = key;
    record.requestHash = hash;
    record.response = persisted.toString();
    record.expiresAt = Instant.now().plusSeconds(86400);
    db.add(record);
    return result;
  }
}
