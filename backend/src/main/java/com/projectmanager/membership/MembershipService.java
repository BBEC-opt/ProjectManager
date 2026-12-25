package com.projectmanager.membership;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.projectmanager.common.*;
import com.projectmanager.project.*;
import com.projectmanager.workspace.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class MembershipService {
  private final Store db;
  private final Policy policy;
  private final Events events;
  private final ObjectMapper json;
  private final List<HandoverParticipant> participants;

  public MembershipService(
      Store db,
      Policy policy,
      Events events,
      ObjectMapper json,
      List<HandoverParticipant> participants) {
    this.db = db;
    this.policy = policy;
    this.events = events;
    this.json = json;
    this.participants = participants;
  }

  private ObjectNode plan(MembershipChange c) {
    try {
      return (ObjectNode) json.readTree(c.plan);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private List<ProjectMember> projects(UUID wid, UUID uid) {
    return db.list(
        ProjectMember.class,
        "select m from ProjectMember m where m.workspaceId=:w and m.accountId=:a and"
            + " m.status='ACTIVE' order by m.projectId",
        "w",
        wid,
        "a",
        uid);
  }

  private HandoverParticipant.Context context(UUID actor, MembershipChange c, UUID pid) {
    return new HandoverParticipant.Context(
        actor, c.workspaceId, pid, c.targetId, c.changeType, c.targetRole);
  }

  private ObjectNode snapshot(UUID actor, MembershipChange c, Project p) {
    var m = policy.projectMember(p.id, c.targetId);
    ObjectNode part = json.createObjectNode();
    part.put("projectId", p.id.toString());
    part.put("projectVersion", p.version);
    part.put("memberVersion", m.version);
    part.put("ownerId", p.ownerId.toString());
    part.put("approved", false);
    ObjectNode duties = part.putObject("responsibilities");
    for (var participant : participants) {
      var list = new ArrayList<>(participant.previewHandover(context(actor, c, p.id)));
      list.sort(Comparator.comparing(HandoverParticipant.Responsibility::id));
      duties.set(participant.module(), json.valueToTree(list));
    }
    part.putObject("assignments");
    return part;
  }

  private void pending(MembershipChange c, JsonNode n) {
    Input.version(c, n);
    if (!c.status.equals("PENDING")) throw ApiException.conflict("成员变更已完成");
  }

  public void authorizeCreate(UUID actor, UUID wid, UUID pid, JsonNode n) {
    UUID target = Input.uuid(n, "targetId");
    if (pid == null) policy.workspace(actor, wid, !actor.equals(target), true);
    else policy.project(actor, pid, !actor.equals(target), true, true);
    if (actor.equals(target) && !n.path("changeType").asText().equals("REMOVE")) {
      if (pid == null) policy.workspace(actor, wid, true, true);
      else policy.project(actor, pid, true, true, true);
    }
  }

  public ObjectNode create(UUID actor, UUID wid, UUID pid, JsonNode n) {
    Input.fields(n, "targetId", "changeType", "targetRole");
    authorizeCreate(actor, wid, pid, n);
    MembershipChange c = new MembershipChange();
    c.targetId = Input.uuid(n, "targetId");
    c.projectId = pid;
    c.requestedBy = actor;
    c.status = "PENDING";
    c.workspaceId = pid == null ? wid : policy.project(actor, pid, false, true, true).workspaceId;
    c.changeType = Input.choice(n, "changeType", "REMOVE", "DOWNGRADE");
    String oldRole =
        pid == null
            ? policy.workspaceMember(c.workspaceId, c.targetId).role
            : policy.projectMember(pid, c.targetId).role;
    if (c.changeType.equals("DOWNGRADE")) {
      c.targetRole =
          pid == null
              ? Input.choice(n, "targetRole", "MEMBER")
              : Input.choice(n, "targetRole", "CONTRIBUTOR", "VIEWER");
      if (pid == null && !oldRole.equals("ADMIN")
          || pid != null && ProjectService.rank(c.targetRole) >= ProjectService.rank(oldRole))
        throw ApiException.invalid("targetRole", "目标角色必须低于当前角色");
    }
    ObjectNode root = json.createObjectNode();
    root.put("workspaceMemberVersion", policy.workspaceMember(c.workspaceId, c.targetId).version);
    ObjectNode parts = root.putObject("projects");
    if (pid != null) parts.set(pid.toString(), snapshot(actor, c, db.lock(Project.class, pid)));
    else if (c.changeType.equals("REMOVE"))
      for (var m : projects(c.workspaceId, c.targetId))
        parts.set(m.projectId.toString(), snapshot(actor, c, db.lock(Project.class, m.projectId)));
    c.plan = root.toString();
    db.add(c);
    db.flush();
    events.record(
        actor,
        c.workspaceId,
        pid,
        "MembershipChangeRequested",
        null,
        null,
        Map.of("changeId", c.id, "targetId", c.targetId, "changeType", c.changeType),
        c.version);
    return view(actor, c, pid);
  }

  public MembershipChange access(UUID actor, UUID wid, UUID pid, UUID cid, boolean manage) {
    if (pid == null) policy.workspace(actor, wid, false, false);
    else policy.project(actor, pid, false, false, true);
    MembershipChange c =
        db.one(
                MembershipChange.class,
                "select c from MembershipChange c where c.id=:c and c.workspaceId=:w",
                "c",
                cid,
                "w",
                pid == null ? wid : db.get(Project.class, pid).workspaceId)
            .orElseThrow(ApiException::missing);
    if (pid == null) {
      if (c.projectId != null) throw ApiException.missing();
      policy.workspace(
          actor, wid, manage || !actor.equals(c.targetId) && !actor.equals(c.requestedBy), manage);
    } else {
      if (!plan(c).path("projects").has(pid.toString())) throw ApiException.missing();
      policy.project(
          actor,
          pid,
          manage || !actor.equals(c.targetId) && !actor.equals(c.requestedBy),
          manage,
          true);
    }
    return c;
  }

  private ObjectNode view(UUID actor, MembershipChange c, UUID pid) {
    ObjectNode out = json.createObjectNode();
    out.put("id", c.id.toString());
    out.put("workspaceId", c.workspaceId.toString());
    if (c.projectId == null) out.putNull("projectId");
    else out.put("projectId", c.projectId.toString());
    out.put("targetId", c.targetId.toString());
    out.put("changeType", c.changeType);
    out.put("targetRole", c.targetRole);
    out.put("status", c.status);
    out.put("version", c.version);
    ObjectNode parts = (ObjectNode) plan(c).get("projects");
    if (pid != null) out.set("plan", parts.get(pid.toString()));
    else {
      ArrayNode states = out.putArray("projects");
      parts
          .fields()
          .forEachRemaining(
              e -> {
                ObjectNode s = states.addObject();
                s.put("projectId", e.getKey());
                s.put("approved", e.getValue().path("approved").asBoolean());
              });
    }
    return out;
  }

  public ObjectNode get(UUID actor, UUID wid, UUID pid, UUID cid) {
    return view(actor, access(actor, wid, pid, cid, false), pid);
  }

  public Pages.Page<ObjectNode> list(UUID actor, UUID wid, UUID pid, String cursor, Integer size) {
    boolean manager;
    if (pid == null) manager = policy.workspace(actor, wid, false, false).role.equals("ADMIN");
    else {
      wid = policy.project(actor, pid, false, false, true).workspaceId;
      manager = policy.projectMember(pid, actor).role.equals("MANAGER");
    }
    int limit = Pages.limit(size);
    String scope =
        pid == null
            ? "c.project_id is null"
            : "jsonb_exists(cast(c.plan as jsonb)->'projects', :project)";
    var query =
        db.em()
            .createNativeQuery(
                "select c.* from membership_change c where c.workspace_id=:workspace and"
                    + " c.id>:after and "
                    + scope
                    + (manager ? "" : " and (c.target_id=:actor or c.requested_by=:actor)")
                    + " order by c.id",
                MembershipChange.class);
    query.setParameter("workspace", wid).setParameter("after", Pages.cursor(cursor));
    if (pid != null) query.setParameter("project", pid.toString());
    if (!manager) query.setParameter("actor", actor);
    @SuppressWarnings("unchecked")
    List<MembershipChange> rows = query.setMaxResults(limit + 1).getResultList();
    return Pages.page(rows, limit, c -> view(actor, c, pid));
  }

  public ObjectNode update(UUID actor, UUID wid, UUID pid, UUID cid, JsonNode n) {
    MembershipChange c = access(actor, wid, pid, cid, true);
    pending(c, n);
    ObjectNode root = plan(c);
    if (pid == null) {
      Input.fields(n, "version", "refresh");
      if (!n.path("refresh").asBoolean()) throw ApiException.invalid("refresh", "请明确刷新交接清单");
      root.put("workspaceMemberVersion", policy.workspaceMember(wid, c.targetId).version);
      ObjectNode parts = root.putObject("projects");
      if (c.changeType.equals("REMOVE"))
        for (var m : projects(wid, c.targetId))
          parts.set(
              m.projectId.toString(), snapshot(actor, c, db.lock(Project.class, m.projectId)));
    } else {
      Input.fields(n, "version", "newOwnerId", "assignments");
      Project p = db.get(Project.class, pid);
      ObjectNode part = snapshot(actor, c, p);
      if (n.hasNonNull("newOwnerId"))
        part.put("newOwnerId", Input.uuid(n, "newOwnerId").toString());
      if (n.has("assignments")) {
        if (!n.get("assignments").isObject())
          throw ApiException.invalid("assignments", "交接分配必须是对象");
        part.set("assignments", n.get("assignments"));
      }
      validatePlan(actor, c, p, part);
      ((ObjectNode) root.get("projects")).set(pid.toString(), part);
    }
    c.plan = root.toString();
    db.flush();
    events.record(
        actor,
        c.workspaceId,
        pid,
        "MembershipPlanUpdated",
        null,
        null,
        Map.of("changeId", c.id),
        c.version);
    return view(actor, c, pid);
  }

  private void validatePlan(UUID actor, MembershipChange c, Project p, JsonNode part) {
    var member = policy.projectMember(p.id, c.targetId);
    if (member.role.equals("MANAGER")
        && db.list(
                    ProjectMember.class,
                    "select m from ProjectMember m where m.projectId=:p and m.status='ACTIVE' and"
                        + " m.role='MANAGER'",
                    "p",
                    p.id)
                .size()
            <= 1) throw new ApiException(409, "LAST_MANAGER", "最后一名项目经理不能退出或降权");
    if (p.ownerId.equals(c.targetId)) {
      UUID next = Input.uuid(part, "newOwnerId");
      if (next.equals(c.targetId)) throw ApiException.invalid("newOwnerId", "负责人必须交接给其他经理");
      policy.workspaceMember(p.workspaceId, next);
      if (!policy.projectMember(p.id, next).role.equals("MANAGER"))
        throw ApiException.invalid("newOwnerId", "接任者必须是有效项目经理");
    }
    Set<String> expectedKeys = new HashSet<>();
    for (var participant : participants)
      for (JsonNode duty : part.path("responsibilities").path(participant.module())) {
        String key = participant.module() + "/" + duty.path("id").asText();
        expectedKeys.add(key);
        JsonNode next = part.path("assignments").get(key);
        if (next == null) throw ApiException.invalid("assignments", "请明确交接每项职责，包括未指派项");
        if (next.isNull()) {
          if (!duty.path("allowUnassigned").asBoolean())
            throw ApiException.invalid("assignments", "此职责必须指定接任者");
        } else {
          UUID uid = UUID.fromString(next.asText());
          if (uid.equals(c.targetId)) throw ApiException.invalid("assignments", "职责不能继续分配给退出或降权成员");
          policy.workspaceMember(p.workspaceId, uid);
          if (policy.projectMember(p.id, uid).role.equals("VIEWER"))
            throw ApiException.invalid("assignments", "观察者不能接任可写职责");
        }
      }
    part.path("assignments")
        .fieldNames()
        .forEachRemaining(
            key -> {
              if (!expectedKeys.contains(key))
                throw ApiException.invalid("assignments", "清单中不存在此职责");
            });
  }

  private void fresh(UUID actor, MembershipChange c, Project p, JsonNode expected) {
    ObjectNode current = snapshot(actor, c, p);
    for (String key : List.of("projectVersion", "memberVersion", "ownerId", "responsibilities"))
      if (!current.get(key).toString().equals(expected.path(key).toString()))
        throw new ApiException(409, "HANDOVER_STALE", "职责或成员状态已变化，请更新方案后重新确认");
  }

  public ObjectNode confirm(UUID actor, UUID wid, UUID pid, UUID cid, JsonNode n) {
    MembershipChange c = access(actor, wid, pid, cid, true);
    Input.fields(n, "version", "reason");
    pending(c, n);
    String reason = Input.text(n, "reason", true, 2000);
    ObjectNode root = plan(c);
    if (pid != null) {
      Project p = db.get(Project.class, pid);
      ObjectNode part = (ObjectNode) root.path("projects").get(pid.toString());
      fresh(actor, c, p, part);
      validatePlan(actor, c, p, part);
      part.put("approved", true);
      part.put("approvedBy", actor.toString());
      if (c.projectId != null) {
        apply(actor, c, p, part, reason);
        c.status = "CONFIRMED";
      }
    } else {
      var member = policy.workspaceMember(wid, c.targetId);
      if (member.version != root.path("workspaceMemberVersion").asLong())
        throw new ApiException(409, "HANDOVER_STALE", "空间成员状态已变化，请刷新清单");
      if (member.role.equals("ADMIN")
          && db.list(
                      WorkspaceMember.class,
                      "select m from WorkspaceMember m where m.workspaceId=:w and m.role='ADMIN'"
                          + " and m.status='ACTIVE'",
                      "w",
                      wid)
                  .size()
              <= 1) throw new ApiException(409, "LAST_ADMIN", "最后一名空间管理员不能退出或降权");
      if (c.changeType.equals("REMOVE")) {
        Set<String> current = new HashSet<>();
        projects(wid, c.targetId).forEach(m -> current.add(m.projectId.toString()));
        Set<String> planned = new HashSet<>();
        root.path("projects").fieldNames().forEachRemaining(planned::add);
        if (!current.equals(planned))
          throw new ApiException(409, "HANDOVER_STALE", "所属项目已变化，请刷新清单");
        for (var m : projects(wid, c.targetId)) {
          Project p = db.lock(Project.class, m.projectId);
          JsonNode part = root.path("projects").get(p.id.toString());
          if (!part.path("approved").asBoolean())
            throw new ApiException(409, "HANDOVER_PENDING", "仍有项目经理尚未确认交接");
          UUID approver = UUID.fromString(part.path("approvedBy").asText());
          policy.workspaceMember(wid, approver);
          if (!policy.projectMember(p.id, approver).role.equals("MANAGER"))
            throw new ApiException(409, "HANDOVER_STALE", "项目确认人的权限已变化");
          fresh(approver, c, p, part);
          validatePlan(approver, c, p, part);
          apply(approver, c, p, part, reason);
        }
      }
      String oldRole = member.role;
      if (c.changeType.equals("REMOVE")) member.status = "REMOVED";
      else member.role = c.targetRole;
      db.flush();
      events.record(
          actor,
          wid,
          null,
          c.changeType.equals("REMOVE") ? "MemberRemoved" : "MemberRoleChanged",
          reason,
          Map.of("accountId", member.accountId, "role", oldRole, "status", "ACTIVE"),
          Map.of("accountId", member.accountId, "role", member.role, "status", member.status),
          member.version);
      c.status = "CONFIRMED";
    }
    c.plan = root.toString();
    db.flush();
    events.record(
        actor,
        c.workspaceId,
        pid,
        "MembershipChangeConfirmed",
        reason,
        null,
        Map.of("changeId", c.id, "status", c.status),
        c.version);
    return view(actor, c, pid);
  }

  private void apply(UUID actor, MembershipChange c, Project p, JsonNode part, String reason) {
    var m = policy.projectMember(p.id, c.targetId);
    var before =
        Map.of("accountId", m.accountId, "role", m.role, "status", m.status, "ownerId", p.ownerId);
    for (var participant : participants) {
      List<HandoverParticipant.Responsibility> expected = new ArrayList<>();
      Map<String, UUID> assignments = new HashMap<>();
      for (JsonNode duty : part.path("responsibilities").path(participant.module())) {
        var value = json.convertValue(duty, HandoverParticipant.Responsibility.class);
        expected.add(value);
        JsonNode next = part.path("assignments").get(participant.module() + "/" + value.id());
        assignments.put(value.id(), next.isNull() ? null : UUID.fromString(next.asText()));
      }
      participant.applyHandover(context(actor, c, p.id), expected, assignments);
    }
    if (p.ownerId.equals(c.targetId)) p.ownerId = Input.uuid(part, "newOwnerId");
    if (c.changeType.equals("REMOVE")) m.status = "REMOVED";
    else m.role = c.targetRole;
    db.flush();
    events.record(
        actor,
        p.workspaceId,
        p.id,
        c.changeType.equals("REMOVE") ? "MemberRemoved" : "MemberRoleChanged",
        reason,
        before,
        Map.of("accountId", m.accountId, "role", m.role, "status", m.status, "ownerId", p.ownerId),
        m.version);
  }
}
