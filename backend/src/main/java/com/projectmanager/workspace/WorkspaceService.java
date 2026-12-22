package com.projectmanager.workspace;

import com.fasterxml.jackson.databind.JsonNode;
import com.projectmanager.common.*;
import com.projectmanager.identity.*;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class WorkspaceService {
  private final Store db;
  private final Policy policy;
  private final Events events;
  private final String publicUrl;

  public WorkspaceService(
      Store db, Policy policy, Events events, @Value("${app.public-url}") String publicUrl) {
    this.db = db;
    this.policy = policy;
    this.events = events;
    this.publicUrl = publicUrl;
  }

  public Views.WorkspaceView create(UUID actor, JsonNode n) {
    Input.fields(n, "name");
    Workspace w = new Workspace();
    w.name = Input.text(n, "name", true, 100);
    db.add(w);
    WorkspaceMember m = new WorkspaceMember();
    m.workspaceId = w.id;
    m.accountId = actor;
    m.role = "ADMIN";
    m.status = "ACTIVE";
    db.add(m);
    db.flush();
    var result = Views.workspace(w, m.role);
    events.record(actor, w.id, null, "WorkspaceCreated", null, null, result, w.version);
    return result;
  }

  @Transactional(readOnly = true)
  public Pages.Page<Views.WorkspaceView> list(UUID actor, String cursor, Integer size) {
    policy.account(actor);
    int limit = Pages.limit(size);
    var rows =
        db.query(
                Workspace.class,
                "select w from Workspace w, WorkspaceMember m where w.id=m.workspaceId and"
                    + " m.accountId=:a and m.status='ACTIVE' and w.id>:c order by w.id",
                "a",
                actor,
                "c",
                Pages.cursor(cursor))
            .setMaxResults(limit + 1)
            .getResultList();
    return Pages.page(
        rows, limit, w -> Views.workspace(w, policy.workspaceMember(w.id, actor).role));
  }

  public Views.WorkspaceView get(UUID actor, UUID wid) {
    var m = policy.workspace(actor, wid, false, false);
    return Views.workspace(db.get(Workspace.class, wid), m.role);
  }

  public Views.WorkspaceView update(UUID actor, UUID wid, JsonNode n) {
    policy.workspace(actor, wid, true, true);
    Input.fields(n, "name", "version");
    Workspace w = db.get(Workspace.class, wid);
    Input.version(w, n);
    var before = Views.workspace(w, "ADMIN");
    if (n.has("name")) w.name = Input.text(n, "name", true, 100);
    db.flush();
    var after = Views.workspace(w, "ADMIN");
    events.record(actor, wid, null, "WorkspaceUpdated", null, before, after, w.version);
    return after;
  }

  public Pages.Page<Views.MemberView> members(UUID actor, UUID wid, String cursor, Integer size) {
    policy.workspace(actor, wid, true, false);
    int limit = Pages.limit(size);
    var rows =
        db.query(
                WorkspaceMember.class,
                "select m from WorkspaceMember m where m.workspaceId=:w and m.status='ACTIVE' and"
                    + " m.id>:c order by m.id",
                "w",
                wid,
                "c",
                Pages.cursor(cursor))
            .setMaxResults(limit + 1)
            .getResultList();
    return Pages.page(rows, limit, m -> Views.member(m, db.get(Account.class, m.accountId).email));
  }

  public Views.MemberView role(UUID actor, UUID wid, UUID uid, JsonNode n) {
    policy.workspace(actor, wid, true, true);
    Input.fields(n, "role", "version");
    var m = policy.workspaceMember(wid, uid);
    Input.version(m, n);
    String role = Input.choice(n, "role", "ADMIN", "MEMBER");
    if (m.role.equals("ADMIN") && role.equals("MEMBER"))
      throw new ApiException(409, "HANDOVER_REQUIRED", "管理员降权请先发起成员变更");
    var before = Views.member(m, db.get(Account.class, uid).email);
    m.role = role;
    db.flush();
    var after = Views.member(m, before.email());
    events.record(actor, wid, null, "MemberRoleChanged", null, before, after, m.version);
    return after;
  }

  public Map<String, Object> invite(UUID actor, UUID wid, JsonNode n) {
    policy.workspace(actor, wid, true, true);
    Input.fields(n, "email", "expiresInDays", "identityVerified");
    if (!n.path("identityVerified").isBoolean() || !n.path("identityVerified").asBoolean())
      throw ApiException.invalid("identityVerified", "请先线下核验此账号持有者的身份");
    String email = IdentityService.email(Input.text(n, "email", true, 254));
    Account account =
        db.one(
                Account.class,
                "select a from Account a where a.email=:e and a.status='ACTIVE'",
                "e",
                email)
            .orElseThrow(() -> ApiException.invalid("email", "仅支持邀请已注册并线下核验的账号"));
    if (db.one(
            WorkspaceMember.class,
            "select m from WorkspaceMember m where m.workspaceId=:w and m.accountId=:a and"
                + " m.status='ACTIVE'",
            "w",
            wid,
            "a",
            account.id)
        .isPresent()) throw ApiException.conflict("此账号已加入空间");
    int days = n.has("expiresInDays") ? n.path("expiresInDays").asInt(0) : 7;
    if (days < 1
        || days > 30
        || (n.has("expiresInDays") && !n.get("expiresInDays").isIntegralNumber()))
      throw ApiException.invalid("expiresInDays", "有效期为 1 至 30 天");
    byte[] bytes = new byte[32];
    new SecureRandom().nextBytes(bytes);
    String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    Invitation i = new Invitation();
    i.workspaceId = wid;
    i.email = email;
    i.tokenHash = Actions.hash(token);
    i.expiresAt = Instant.now().plusSeconds(days * 86400L);
    i.status = "PENDING";
    i.invitedBy = actor;
    db.add(i);
    db.flush();
    events.record(
        actor, wid, null, "InvitationCreated", null, null, Views.invitation(i), i.version);
    return Map.of(
        "invitation",
        Views.invitation(i),
        "invitationUrl",
        publicUrl + "/invite#" + token,
        "token",
        token);
  }

  public Pages.Page<Views.InvitationView> invitations(
      UUID actor, UUID wid, String cursor, Integer size) {
    policy.workspace(actor, wid, true, false);
    int limit = Pages.limit(size);
    var rows =
        db.query(
                Invitation.class,
                "select i from Invitation i where i.workspaceId=:w and i.id>:c order by i.id",
                "w",
                wid,
                "c",
                Pages.cursor(cursor))
            .setMaxResults(limit + 1)
            .getResultList();
    return Pages.page(rows, limit, Views::invitation);
  }

  public Views.InvitationView revoke(UUID actor, UUID wid, UUID iid, JsonNode n) {
    policy.workspace(actor, wid, true, true);
    Input.fields(n, "version");
    Invitation i =
        db.one(
                Invitation.class,
                "select i from Invitation i where i.id=:i and i.workspaceId=:w",
                "i",
                iid,
                "w",
                wid)
            .orElseThrow(ApiException::missing);
    db.em().refresh(i, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
    if (i.status.equals("REVOKED")) return Views.invitation(i);
    Input.version(i, n);
    if (!i.status.equals("PENDING")) throw ApiException.conflict("邀请已处理");
    var before = Views.invitation(i);
    i.status = "REVOKED";
    db.flush();
    events.record(
        actor, wid, null, "InvitationRevoked", null, before, Views.invitation(i), i.version);
    return Views.invitation(i);
  }

  public Invitation authorizeAccept(UUID actor, JsonNode n) {
    Input.fields(n, "token");
    String token = Input.text(n, "token", true, 128);
    Invitation i =
        db.one(
                Invitation.class,
                "select i from Invitation i where i.tokenHash=:h",
                "h",
                Actions.hash(token))
            .orElseThrow(ApiException::missing);
    if (!i.email.equals(db.get(Account.class, actor).email)) throw ApiException.forbidden();
    if (i.status.equals("ACCEPTED")) policy.workspace(actor, i.workspaceId, false, false);
    return i;
  }

  public Views.WorkspaceView accept(UUID actor, JsonNode n) {
    Invitation i = authorizeAccept(actor, n);
    Workspace w = db.lock(Workspace.class, i.workspaceId);
    db.em().refresh(i, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
    if (i.status.equals("ACCEPTED")) return get(actor, w.id);
    if (!i.status.equals("PENDING") || !i.expiresAt.isAfter(Instant.now()))
      throw new ApiException(409, "INVITATION_UNAVAILABLE", "邀请已撤销或过期");
    WorkspaceMember member =
        db.one(
                WorkspaceMember.class,
                "select m from WorkspaceMember m where m.workspaceId=:w and m.accountId=:a",
                "w",
                w.id,
                "a",
                actor)
            .orElse(null);
    if (member == null) {
      member = new WorkspaceMember();
      member.workspaceId = w.id;
      member.accountId = actor;
      member.role = "MEMBER";
      member.status = "ACTIVE";
      db.add(member);
    } else if (member.status.equals("REMOVED")) {
      member.status = "ACTIVE";
      member.role = "MEMBER";
    }
    i.status = "ACCEPTED";
    db.flush();
    events.record(
        actor, w.id, null, "InvitationAccepted", null, null, Views.invitation(i), i.version);
    return Views.workspace(w, member.role);
  }
}
