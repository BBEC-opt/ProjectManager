package com.projectmanager.project;

import com.fasterxml.jackson.databind.JsonNode;
import com.projectmanager.common.*;
import com.projectmanager.identity.Account;
import com.projectmanager.workspace.WorkspaceMember;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class ProjectService {
  private final Store db;
  private final Policy policy;
  private final Events events;

  public ProjectService(Store db, Policy policy, Events events) {
    this.db = db;
    this.policy = policy;
    this.events = events;
  }

  private Views.ProjectView view(Project p, UUID actor) {
    return Views.project(p, policy.projectMember(p.id, actor).role);
  }

  public Views.ProjectView create(UUID actor, UUID wid, JsonNode n) {
    policy.workspace(actor, wid, false, true);
    Input.fields(n, "name", "background", "goal", "scope", "startDate", "endDate", "timezone");
    Project p = new Project();
    p.workspaceId = wid;
    p.name = Input.text(n, "name", true, 150);
    p.background = Input.text(n, "background", false, 10000);
    p.goal = Input.text(n, "goal", true, 10000);
    p.scope = Input.text(n, "scope", false, 10000);
    p.startDate = Input.date(n, "startDate");
    p.endDate = Input.date(n, "endDate");
    Input.dates(p.startDate, p.endDate);
    p.timezone = Input.timezone(n);
    p.status = "ACTIVE";
    p.ownerId = actor;
    db.add(p);
    ProjectMember m = new ProjectMember();
    m.projectId = p.id;
    m.workspaceId = wid;
    m.accountId = actor;
    m.role = "MANAGER";
    m.status = "ACTIVE";
    db.add(m);
    db.flush();
    var result = view(p, actor);
    events.record(actor, wid, p.id, "ProjectCreated", null, null, result, p.version);
    return result;
  }

  public Pages.Page<Views.ProjectView> list(
      UUID actor, UUID wid, String status, String search, String cursor, Integer size) {
    policy.workspace(actor, wid, false, false);
    int limit = Pages.limit(size);
    if (status != null && !Set.of("ACTIVE", "ARCHIVED").contains(status))
      throw ApiException.invalid("status", "未知项目状态");
    String filter = status == null ? "" : " and p.status=:s";
    String term = search == null ? "" : search.trim().toLowerCase(Locale.ROOT);
    if (term.length() > 150) throw ApiException.invalid("search", "搜索内容过长");
    if (!term.isEmpty()) filter += " and lower(p.name) like :search escape '!'";
    var q =
        db.query(
            Project.class,
            "select p from Project p, ProjectMember m where p.workspaceId=:w and m.projectId=p.id"
                + " and m.accountId=:a and m.status='ACTIVE' and p.id>:c"
                + filter
                + " order by p.id",
            "w",
            wid,
            "a",
            actor,
            "c",
            Pages.cursor(cursor));
    if (status != null) q.setParameter("s", status);
    if (!term.isEmpty())
      q.setParameter(
          "search", "%" + term.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
    return Pages.page(q.setMaxResults(limit + 1).getResultList(), limit, p -> view(p, actor));
  }

  public Views.ProjectView get(UUID actor, UUID pid) {
    return view(policy.project(actor, pid, false, false, true), actor);
  }

  public Views.ProjectView update(UUID actor, UUID pid, JsonNode n) {
    Project p = policy.project(actor, pid, true, true, false);
    Input.fields(
        n, "name", "background", "goal", "scope", "startDate", "endDate", "timezone", "version");
    Input.version(p, n);
    var before = view(p, actor);
    if (n.has("name")) p.name = Input.text(n, "name", true, 150);
    if (n.has("background")) p.background = Input.text(n, "background", false, 10000);
    if (n.has("goal")) p.goal = Input.text(n, "goal", true, 10000);
    if (n.has("scope")) p.scope = Input.text(n, "scope", false, 10000);
    if (n.has("startDate")) p.startDate = Input.date(n, "startDate");
    if (n.has("endDate")) p.endDate = Input.date(n, "endDate");
    Input.dates(p.startDate, p.endDate);
    if (n.has("timezone")) p.timezone = Input.timezone(n);
    db.flush();
    var after = view(p, actor);
    events.record(actor, p.workspaceId, p.id, "ProjectUpdated", null, before, after, p.version);
    return after;
  }

  public Pages.Page<Views.MemberView> members(UUID actor, UUID pid, String cursor, Integer size) {
    policy.project(actor, pid, false, false, true);
    int limit = Pages.limit(size);
    return Pages.page(
        db.query(
                ProjectMember.class,
                "select m from ProjectMember m where m.projectId=:p and m.status='ACTIVE' and"
                    + " m.id>:c order by m.id",
                "p",
                pid,
                "c",
                Pages.cursor(cursor))
            .setMaxResults(limit + 1)
            .getResultList(),
        limit,
        m -> Views.member(m, db.get(Account.class, m.accountId).email));
  }

  public Pages.Page<Views.MemberView> candidates(
      UUID actor, UUID pid, String search, String cursor, Integer size) {
    Project p = policy.project(actor, pid, true, false, true);
    int limit = Pages.limit(size);
    String term = search == null ? "" : search.trim().toLowerCase(Locale.ROOT);
    if (term.length() > 254) throw ApiException.invalid("search", "搜索内容过长");
    term = term.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    var rows =
        db.query(
                WorkspaceMember.class,
                "select w from WorkspaceMember w, Account a where w.workspaceId=:w and"
                    + " w.status='ACTIVE' and a.id=w.accountId and a.status='ACTIVE' and"
                    + " lower(a.email) like :s escape '!' and w.id>:c and not exists (select m.id"
                    + " from ProjectMember m where m.projectId=:p and m.accountId=w.accountId and"
                    + " m.status='ACTIVE') order by w.id",
                "w",
                p.workspaceId,
                "s",
                "%" + term + "%",
                "c",
                Pages.cursor(cursor),
                "p",
                pid)
            .setMaxResults(limit + 1)
            .getResultList();
    return Pages.page(
        rows,
        limit,
        m ->
            new Views.MemberView(
                m.id, m.accountId, db.get(Account.class, m.accountId).email, null, null, 0));
  }

  public Views.MemberView addMember(UUID actor, UUID pid, JsonNode n) {
    Project p = policy.project(actor, pid, true, true, false);
    Input.fields(n, "accountId", "role");
    UUID uid = Input.uuid(n, "accountId");
    policy.workspaceMember(p.workspaceId, uid);
    String role = Input.choice(n, "role", "MANAGER", "CONTRIBUTOR", "VIEWER");
    ProjectMember m =
        db.one(
                ProjectMember.class,
                "select m from ProjectMember m where m.projectId=:p and m.accountId=:a",
                "p",
                pid,
                "a",
                uid)
            .orElse(null);
    if (m != null && m.status.equals("ACTIVE")) throw ApiException.conflict("成员已加入项目");
    if (m == null) {
      m = new ProjectMember();
      m.workspaceId = p.workspaceId;
      m.projectId = pid;
      m.accountId = uid;
      m.status = "ACTIVE";
      m.role = role;
      db.add(m);
    } else {
      m.status = "ACTIVE";
      m.role = role;
    }
    db.flush();
    var result = Views.member(m, db.get(Account.class, uid).email);
    events.record(actor, p.workspaceId, pid, "ProjectMemberAdded", null, null, result, m.version);
    return result;
  }

  public Views.MemberView role(UUID actor, UUID pid, UUID uid, JsonNode n) {
    Project p = policy.project(actor, pid, true, true, false);
    Input.fields(n, "role", "version");
    ProjectMember m = policy.projectMember(pid, uid);
    Input.version(m, n);
    String role = Input.choice(n, "role", "MANAGER", "CONTRIBUTOR", "VIEWER");
    if (rank(role) < rank(m.role))
      throw new ApiException(409, "HANDOVER_REQUIRED", "成员降权需要先检查职责交接");
    var before = Views.member(m, db.get(Account.class, uid).email);
    m.role = role;
    db.flush();
    var after = Views.member(m, before.email());
    events.record(actor, p.workspaceId, pid, "MemberRoleChanged", null, before, after, m.version);
    return after;
  }

  public static int rank(String role) {
    return switch (role) {
      case "MANAGER" -> 3;
      case "CONTRIBUTOR" -> 2;
      case "VIEWER" -> 1;
      default -> 0;
    };
  }

  public Views.ProjectView transfer(UUID actor, UUID pid, JsonNode n) {
    Project p = policy.project(actor, pid, true, true, true);
    Input.fields(n, "newOwnerId", "version", "reason");
    Input.version(p, n);
    String reason = Input.text(n, "reason", true, 2000);
    UUID next = Input.uuid(n, "newOwnerId");
    policy.workspaceMember(p.workspaceId, next);
    if (!policy.projectMember(pid, next).role.equals("MANAGER"))
      throw ApiException.invalid("newOwnerId", "接任者必须是有效项目经理");
    var before = view(p, actor);
    p.ownerId = next;
    db.flush();
    var after = view(p, actor);
    events.record(
        actor, p.workspaceId, pid, "ProjectOwnerTransferred", reason, before, after, p.version);
    return after;
  }

  public Views.ProjectView lifecycle(UUID actor, UUID pid, boolean archive, JsonNode n) {
    Project p = policy.project(actor, pid, true, true, true);
    Input.fields(n, "version", "reason");
    String reason = Input.text(n, "reason", true, 2000);
    String status = archive ? "ARCHIVED" : "ACTIVE";
    if (p.status.equals(status)) return view(p, actor);
    Input.version(p, n);
    var before = view(p, actor);
    p.status = status;
    p.lifecycleVersion++;
    db.flush();
    var after = view(p, actor);
    events.record(
        actor,
        p.workspaceId,
        pid,
        archive ? "ProjectArchived" : "ProjectRestored",
        reason,
        before,
        after,
        p.version);
    return after;
  }

  private Milestone milestone(UUID pid, UUID mid) {
    return db.one(
            Milestone.class,
            "select m from Milestone m where m.id=:m and m.projectId=:p",
            "m",
            mid,
            "p",
            pid)
        .orElseThrow(ApiException::missing);
  }

  public Pages.Page<Views.MilestoneView> milestones(
      UUID actor, UUID pid, String cursor, Integer size) {
    policy.project(actor, pid, false, false, true);
    int limit = Pages.limit(size);
    return Pages.page(
        db.query(
                Milestone.class,
                "select m from Milestone m where m.projectId=:p and m.id>:c order by m.id",
                "p",
                pid,
                "c",
                Pages.cursor(cursor))
            .setMaxResults(limit + 1)
            .getResultList(),
        limit,
        Views::milestone);
  }

  public Views.MilestoneView saveMilestone(UUID actor, UUID pid, UUID mid, JsonNode n) {
    Project p = policy.project(actor, pid, true, true, false);
    Input.fields(n, "title", "goal", "dueDate", "completionCriteria", "version");
    Milestone m;
    Views.MilestoneView before = null;
    if (mid == null) {
      m = new Milestone();
      m.workspaceId = p.workspaceId;
      m.projectId = pid;
      m.status = "PLANNED";
    } else {
      m = milestone(pid, mid);
      Input.version(m, n);
      before = Views.milestone(m);
      if (m.status.equals("COMPLETED")) throw ApiException.conflict("请先重开里程碑再修改完成条件");
    }
    if (mid == null || n.has("title")) m.title = Input.text(n, "title", true, 150);
    if (n.has("goal")) m.goal = Input.text(n, "goal", false, 10000);
    if (n.has("dueDate")) m.dueDate = Input.date(n, "dueDate");
    if (mid == null || n.has("completionCriteria"))
      m.completionCriteria = Input.text(n, "completionCriteria", true, 10000);
    if (mid == null) db.add(m);
    db.flush();
    var after = Views.milestone(m);
    events.record(actor, p.workspaceId, pid, "MilestoneChanged", null, before, after, m.version);
    return after;
  }

  public Views.MilestoneView milestoneAction(
      UUID actor, UUID pid, UUID mid, boolean complete, JsonNode n) {
    Project p = policy.project(actor, pid, true, true, false);
    Input.fields(n, "version", "reason", "completionNote");
    Milestone m = milestone(pid, mid);
    Input.version(m, n);
    String reason = Input.text(n, "reason", true, 2000);
    String note = complete ? Input.text(n, "completionNote", true, 10000) : null;
    String status = complete ? "COMPLETED" : "PLANNED";
    if (m.status.equals(status)) throw ApiException.conflict("里程碑已处于目标状态");
    var before = Views.milestone(m);
    m.status = status;
    m.completedAt = complete ? Instant.now() : null;
    m.completionNote = note;
    db.flush();
    var after = Views.milestone(m);
    events.record(actor, p.workspaceId, pid, "MilestoneChanged", reason, before, after, m.version);
    return after;
  }
}
