package com.projectmanager.membership;

import com.projectmanager.common.BaseEntity;
import jakarta.persistence.*;
import java.util.UUID;

@Entity
@Table(name = "membership_change")
public class MembershipChange extends BaseEntity {
  public UUID workspaceId;
  public UUID projectId;
  public UUID targetId;
  public String changeType;
  public String targetRole;
  public String status;
  public UUID requestedBy;

  @Column(columnDefinition = "text")
  public String plan;
}
