package com.projectmanager.project;

import com.projectmanager.common.BaseEntity;
import jakarta.persistence.*;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "project")
public class Project extends BaseEntity {
  public UUID workspaceId;
  public String name;

  @Column(columnDefinition = "text")
  public String background;

  @Column(columnDefinition = "text")
  public String goal;

  @Column(columnDefinition = "text")
  public String scope;

  public UUID ownerId;
  public LocalDate startDate;
  public LocalDate endDate;
  public String timezone;
  public String status;
  public long lifecycleVersion;
}
