package com.projectmanager.common;

import java.security.Principal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@Transactional(readOnly = true)
@RequestMapping("/api/v1")
public class AuditController {
  private final Policy policy;
  private final Store db;

  public AuditController(Policy policy, Store db) {
    this.policy = policy;
    this.db = db;
  }

  record AuditView(
      UUID id, UUID actorId, String action, String reason, String payload, Instant createdAt) {}

  @GetMapping({"/workspaces/{wid}/audit", "/projects/{pid}/audit"})
  Object audit(
      Principal p,
      @PathVariable(required = false) UUID wid,
      @PathVariable(required = false) UUID pid,
      @RequestParam(required = false) String cursor,
      @RequestParam(required = false) Integer limit) {
    UUID actor = UUID.fromString(p.getName());
    if (pid == null) policy.workspace(actor, wid, true, false);
    else policy.project(actor, pid, false, false, true);
    String where =
        pid == null ? "a.workspaceId=:scope and a.projectId is null" : "a.projectId=:scope";
    int count = Pages.limit(limit);
    UUID scope = pid == null ? wid : pid;
    AuditLog after = null;
    if (cursor != null && !cursor.isBlank())
      after =
          db.one(
                  AuditLog.class,
                  "select a from AuditLog a where " + where + " and a.id=:c",
                  "scope",
                  scope,
                  "c",
                  Pages.cursor(cursor))
              .orElseThrow(() -> ApiException.invalid("cursor", "无效的分页游标"));
    var query =
        db.query(
            AuditLog.class,
            "select a from AuditLog a where "
                + where
                + (after == null
                    ? ""
                    : " and (a.createdAt<:time or (a.createdAt=:time and a.id<:id))")
                + " order by a.createdAt desc, a.id desc",
            "scope",
            scope);
    if (after != null) query.setParameter("time", after.createdAt).setParameter("id", after.id);
    return Pages.page(
        query.setMaxResults(count + 1).getResultList(),
        count,
        a -> new AuditView(a.id, a.actorId, a.action, a.reason, a.payload, a.createdAt));
  }
}
