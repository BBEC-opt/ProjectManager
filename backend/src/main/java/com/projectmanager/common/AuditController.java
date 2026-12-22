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
    var rows =
        db.query(
                AuditLog.class,
                "select a from AuditLog a where " + where + " and a.id>:c order by a.id",
                "scope",
                pid == null ? wid : pid,
                "c",
                Pages.cursor(cursor))
            .setMaxResults(count + 1)
            .getResultList();
    return Pages.page(
        rows,
        count,
        a -> new AuditView(a.id, a.actorId, a.action, a.reason, a.payload, a.createdAt));
  }
}
