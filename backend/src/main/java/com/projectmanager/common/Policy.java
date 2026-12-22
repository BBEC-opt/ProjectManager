package com.projectmanager.common;

import com.projectmanager.identity.Account;
import com.projectmanager.project.*;
import com.projectmanager.workspace.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** All writers acquire workspace, then project locks. Never cache authorization in a session. */
@Service
@Transactional
public class Policy {
  private final Store db;

  public Policy(Store db) {
    this.db = db;
  }

  public void account(UUID actor) {
    if (!db.get(Account.class, actor).status.equals("ACTIVE"))
      throw new ApiException(401, "UNAUTHENTICATED", "账号不可用");
  }

  public WorkspaceMember workspace(UUID actor, UUID wid, boolean admin, boolean lock) {
    account(actor);
    WorkspaceMember member = workspaceMember(wid, actor);
    if (lock) {
      db.lock(Workspace.class, wid);
      db.em().refresh(member);
    }
    if (!member.status.equals("ACTIVE")) throw ApiException.missing();
    if (admin && !member.role.equals("ADMIN")) throw ApiException.forbidden();
    return member;
  }

  public WorkspaceMember workspaceMember(UUID wid, UUID uid) {
    return db.one(
            WorkspaceMember.class,
            "select m from WorkspaceMember m where m.workspaceId=:w and m.accountId=:a and"
                + " m.status='ACTIVE'",
            "w",
            wid,
            "a",
            uid)
        .orElseThrow(ApiException::missing);
  }

  public ProjectMember projectMember(UUID pid, UUID uid) {
    return db.one(
            ProjectMember.class,
            "select m from ProjectMember m where m.projectId=:p and m.accountId=:a and"
                + " m.status='ACTIVE'",
            "p",
            pid,
            "a",
            uid)
        .orElseThrow(ApiException::missing);
  }

  public Project project(
      UUID actor, UUID pid, boolean manager, boolean write, boolean allowArchived) {
    account(actor);
    Project p =
        db.one(
                Project.class,
                "select p from Project p, ProjectMember m, WorkspaceMember w where p.id=:p and"
                    + " m.projectId=p.id and m.accountId=:a and m.status='ACTIVE' and"
                    + " w.workspaceId=p.workspaceId and w.accountId=:a and w.status='ACTIVE'",
                "p",
                pid,
                "a",
                actor)
            .orElseThrow(ApiException::missing);
    if (write) {
      workspace(actor, p.workspaceId, false, true);
      p = db.lock(Project.class, pid);
    }
    ProjectMember member = projectMember(pid, actor);
    if (write) db.em().refresh(member);
    if (!member.status.equals("ACTIVE")) throw ApiException.missing();
    if (manager && !member.role.equals("MANAGER")) throw ApiException.forbidden();
    if (write && !allowArchived && p.status.equals("ARCHIVED"))
      throw new ApiException(409, "PROJECT_ARCHIVED", "项目已归档，请先恢复");
    return p;
  }

  public void requireProjectPermission(UUID actor, UUID pid, String action) {
    switch (action) {
      case "READ" -> project(actor, pid, false, false, true);
      case "MANAGE" -> project(actor, pid, true, true, false);
      case "WRITE" -> {
        project(actor, pid, false, true, false);
        if (projectMember(pid, actor).role.equals("VIEWER")) throw ApiException.forbidden();
      }
      default -> throw ApiException.invalid("action", "未知权限操作");
    }
  }

  public Views.ProjectView getProjectContext(UUID actor, UUID pid) {
    return Views.project(project(actor, pid, false, false, true), projectMember(pid, actor).role);
  }

  public List<Views.MemberView> listAssignableMembers(UUID actor, UUID pid) {
    project(actor, pid, false, false, true);
    return db
        .list(
            ProjectMember.class,
            "select m from ProjectMember m, WorkspaceMember w where m.projectId=:p and"
                + " m.status='ACTIVE' and m.role<>'VIEWER' and w.workspaceId=m.workspaceId and"
                + " w.accountId=m.accountId and w.status='ACTIVE'",
            "p",
            pid)
        .stream()
        .map(m -> Views.member(m, db.get(Account.class, m.accountId).email))
        .toList();
  }

  public void requireLifecycle(UUID actor, UUID pid, long version) {
    Project p = project(actor, pid, false, true, false);
    if (p.lifecycleVersion != version)
      throw new ApiException(409, "LIFECYCLE_CONFLICT", "项目生命周期已变化，请重新生成方案");
  }
}
