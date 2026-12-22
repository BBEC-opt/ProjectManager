package com.projectmanager.workspace;

import com.projectmanager.common.BaseEntity;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "workspace_invitation")
public class Invitation extends BaseEntity {
  public UUID workspaceId;
  public String email;
  public String tokenHash;
  public Instant expiresAt;
  public String status;
  public UUID invitedBy;
}
