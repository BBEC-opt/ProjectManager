package com.projectmanager.common;

import com.projectmanager.identity.Account;
import com.projectmanager.project.*;
import com.projectmanager.workspace.*;
import java.time.*;
import java.util.UUID;

public final class Views {
  public record AccountView(UUID id, String email) {}

  public record WorkspaceView(UUID id, String name, String role, long version) {}

  public record MemberView(
      UUID id, UUID accountId, String email, String role, String status, long version) {}

  public record InvitationView(
      UUID id, String email, String status, Instant expiresAt, long version) {}

  public record ProjectView(
      UUID id,
      UUID workspaceId,
      String name,
      String background,
      String goal,
      String scope,
      UUID ownerId,
      LocalDate startDate,
      LocalDate endDate,
      String timezone,
      String status,
      long lifecycleVersion,
      long version,
      String role) {}

  public record MilestoneView(
      UUID id,
      UUID projectId,
      String title,
      String goal,
      LocalDate dueDate,
      String completionCriteria,
      String status,
      Instant completedAt,
      String completionNote,
      long version) {}

  public static AccountView account(Account a) {
    return new AccountView(a.id, a.email);
  }

  public static WorkspaceView workspace(Workspace w, String role) {
    return new WorkspaceView(w.id, w.name, role, w.version);
  }

  public static MemberView member(WorkspaceMember m, String email) {
    return new MemberView(m.id, m.accountId, email, m.role, m.status, m.version);
  }

  public static MemberView member(ProjectMember m, String email) {
    return new MemberView(m.id, m.accountId, email, m.role, m.status, m.version);
  }

  public static InvitationView invitation(Invitation i) {
    return new InvitationView(
        i.id,
        i.email,
        i.status.equals("PENDING") && i.expiresAt.isBefore(Instant.now()) ? "EXPIRED" : i.status,
        i.expiresAt,
        i.version);
  }

  public static ProjectView project(Project p, String role) {
    return new ProjectView(
        p.id,
        p.workspaceId,
        p.name,
        p.background,
        p.goal,
        p.scope,
        p.ownerId,
        p.startDate,
        p.endDate,
        p.timezone,
        p.status,
        p.lifecycleVersion,
        p.version,
        role);
  }

  public static MilestoneView milestone(Milestone m) {
    return new MilestoneView(
        m.id,
        m.projectId,
        m.title,
        m.goal,
        m.dueDate,
        m.completionCriteria,
        m.status,
        m.completedAt,
        m.completionNote,
        m.version);
  }
}
