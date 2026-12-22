package com.projectmanager.common;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "outbox_event")
public class OutboxEvent extends BaseEntity {
  public UUID actorId;
  public UUID workspaceId;
  public UUID projectId;
  public String action;

  @Column(columnDefinition = "text")
  public String payload;

  public long aggregateVersion;
  public Instant publishedAt;
  public int attempts;
  public Instant nextAttemptAt;
}
