package com.projectmanager.common;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "idempotency_record")
public class IdempotencyRecord extends BaseEntity {
  public UUID actorId;
  public String requestKey;

  @Column(columnDefinition = "text")
  public String scope;

  public String requestHash;

  @Column(columnDefinition = "text")
  public String response;

  public Instant expiresAt;
}
