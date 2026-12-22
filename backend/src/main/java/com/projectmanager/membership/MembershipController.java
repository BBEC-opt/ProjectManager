package com.projectmanager.membership;

import com.fasterxml.jackson.databind.JsonNode;
import com.projectmanager.common.Actions;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class MembershipController {
  private final MembershipService service;
  private final Actions actions;

  public MembershipController(MembershipService service, Actions actions) {
    this.service = service;
    this.actions = actions;
  }

  private UUID actor(Principal p) {
    return UUID.fromString(p.getName());
  }

  @GetMapping({"/workspaces/{wid}/membership-changes", "/projects/{pid}/membership-changes"})
  Object list(
      Principal p,
      @PathVariable(required = false) UUID wid,
      @PathVariable(required = false) UUID pid,
      @RequestParam(required = false) String cursor,
      @RequestParam(required = false) Integer limit) {
    return service.list(actor(p), wid, pid, cursor, limit);
  }

  @PostMapping({"/workspaces/{wid}/membership-changes", "/projects/{pid}/membership-changes"})
  @ResponseStatus(HttpStatus.CREATED)
  Object create(
      Principal p,
      @PathVariable(required = false) UUID wid,
      @PathVariable(required = false) UUID pid,
      @RequestBody JsonNode n,
      @RequestHeader(value = "Idempotency-Key", required = false) String key) {
    return actions.run(
        actor(p),
        scope(wid, pid),
        key,
        n,
        () -> service.authorizeCreate(actor(p), wid, pid, n),
        () -> service.create(actor(p), wid, pid, n));
  }

  @GetMapping({
    "/workspaces/{wid}/membership-changes/{cid}",
    "/projects/{pid}/membership-changes/{cid}"
  })
  Object get(
      Principal p,
      @PathVariable(required = false) UUID wid,
      @PathVariable(required = false) UUID pid,
      @PathVariable UUID cid) {
    return service.get(actor(p), wid, pid, cid);
  }

  @PatchMapping({
    "/workspaces/{wid}/membership-changes/{cid}",
    "/projects/{pid}/membership-changes/{cid}"
  })
  Object update(
      Principal p,
      @PathVariable(required = false) UUID wid,
      @PathVariable(required = false) UUID pid,
      @PathVariable UUID cid,
      @RequestBody JsonNode n) {
    return service.update(actor(p), wid, pid, cid, n);
  }

  @PostMapping({
    "/workspaces/{wid}/membership-changes/{cid}/confirm",
    "/projects/{pid}/membership-changes/{cid}/confirm"
  })
  Object confirm(
      Principal p,
      @PathVariable(required = false) UUID wid,
      @PathVariable(required = false) UUID pid,
      @PathVariable UUID cid,
      @RequestBody JsonNode n,
      @RequestHeader(value = "Idempotency-Key", required = false) String key) {
    return actions.run(
        actor(p),
        scope(wid, pid) + "/" + cid + "/confirm",
        key,
        n,
        () -> service.access(actor(p), wid, pid, cid, true),
        () -> service.confirm(actor(p), wid, pid, cid, n));
  }

  private String scope(UUID wid, UUID pid) {
    return (pid == null ? "/workspaces/" + wid : "/projects/" + pid) + "/membership-changes";
  }
}
