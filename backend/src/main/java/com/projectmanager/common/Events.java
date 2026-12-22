package com.projectmanager.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public class Events {
  private final Store db;
  private final ObjectMapper json;

  public Events(Store db, ObjectMapper json) {
    this.db = db;
    this.json = json;
  }

  public String json(Object value) {
    try {
      return json.writeValueAsString(value);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  public void record(
      UUID actor,
      UUID workspace,
      UUID project,
      String action,
      String reason,
      Object before,
      Object after,
      long version) {
    db.flush();
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("before", before);
    payload.put("after", after);
    AuditLog log = new AuditLog();
    log.actorId = actor;
    log.workspaceId = workspace;
    log.projectId = project;
    log.action = action;
    log.reason = reason;
    log.payload = json(payload);
    db.add(log);
    OutboxEvent event = new OutboxEvent();
    event.actorId = actor;
    event.workspaceId = workspace;
    event.projectId = project;
    event.action = action;
    event.aggregateVersion = version;
    event.nextAttemptAt = Instant.now();
    Map<String, Object> envelope = new LinkedHashMap<>();
    envelope.put("eventId", event.id);
    envelope.put("workspaceId", workspace);
    envelope.put("projectId", project);
    envelope.put("actorId", actor);
    envelope.put("aggregateVersion", version);
    envelope.put("occurredAt", event.createdAt);
    envelope.put("action", action);
    envelope.put("changes", payload);
    event.payload = json(envelope);
    db.add(event);
  }
}
