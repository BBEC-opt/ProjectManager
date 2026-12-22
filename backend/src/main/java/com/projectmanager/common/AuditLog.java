package com.projectmanager.common;

import jakarta.persistence.*;
import java.util.UUID;

@Entity
@Table(name = "audit_log")
public class AuditLog extends BaseEntity {
  public UUID actorId;
  public UUID workspaceId;
  public UUID projectId;
  public String action;

  @Column(columnDefinition = "text")
  public String reason;

  @Column(columnDefinition = "text")
  public String payload;
}
