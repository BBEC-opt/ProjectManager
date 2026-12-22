package com.projectmanager.project;

import com.projectmanager.common.BaseEntity;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "milestone")
public class Milestone extends BaseEntity {
  public UUID workspaceId;
  public UUID projectId;
  public String title;

  @Column(columnDefinition = "text")
  public String goal;

  public LocalDate dueDate;

  @Column(columnDefinition = "text")
  public String completionCriteria;

  public String status;
  public Instant completedAt;

  @Column(columnDefinition = "text")
  public String completionNote;
}
