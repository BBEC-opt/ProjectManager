package com.projectmanager.project;

import com.projectmanager.common.BaseEntity;
import jakarta.persistence.*;
import java.util.UUID;

@Entity
@Table(name = "project_member")
public class ProjectMember extends BaseEntity {
  public UUID workspaceId;
  public UUID projectId;
  public UUID accountId;
  public String role;
  public String status;
}
