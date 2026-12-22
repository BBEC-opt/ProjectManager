package com.projectmanager.workspace;

import com.projectmanager.common.BaseEntity;
import jakarta.persistence.*;
import java.util.UUID;

@Entity
@Table(name = "workspace_member")
public class WorkspaceMember extends BaseEntity {
  public UUID workspaceId;
  public UUID accountId;
  public String role;
  public String status;
}
