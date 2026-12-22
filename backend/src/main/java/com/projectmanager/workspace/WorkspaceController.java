package com.projectmanager.workspace;

import com.fasterxml.jackson.databind.JsonNode;
import com.projectmanager.common.*;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class WorkspaceController {
  private final WorkspaceService service;
  private final Policy policy;
  private final Actions actions;

  public WorkspaceController(WorkspaceService service, Policy policy, Actions actions) {
    this.service = service;
    this.policy = policy;
    this.actions = actions;
  }

  private UUID actor(Principal p) {
    return UUID.fromString(p.getName());
  }

  @GetMapping("/workspaces")
  Object list(
      Principal p,
      @RequestParam(required = false) String cursor,
      @RequestParam(required = false) Integer limit) {
    return service.list(actor(p), cursor, limit);
  }

  @PostMapping("/workspaces")
  @ResponseStatus(HttpStatus.CREATED)
  Object create(
      Principal p,
      @RequestBody JsonNode n,
      @RequestHeader(value = "Idempotency-Key", required = false) String key) {
    return actions.run(
        actor(p),
        "/workspaces",
        key,
        n,
        () -> policy.account(actor(p)),
        () -> service.create(actor(p), n));
  }

  @GetMapping("/workspaces/{wid}")
  Object get(Principal p, @PathVariable UUID wid) {
    return service.get(actor(p), wid);
  }

  @PatchMapping("/workspaces/{wid}")
  Object update(Principal p, @PathVariable UUID wid, @RequestBody JsonNode n) {
    return service.update(actor(p), wid, n);
  }

  @GetMapping("/workspaces/{wid}/members")
  Object members(
      Principal p,
      @PathVariable UUID wid,
      @RequestParam(required = false) String cursor,
      @RequestParam(required = false) Integer limit) {
    return service.members(actor(p), wid, cursor, limit);
  }

  @PatchMapping("/workspaces/{wid}/members/{uid}")
  Object role(
      Principal p, @PathVariable UUID wid, @PathVariable UUID uid, @RequestBody JsonNode n) {
    return service.role(actor(p), wid, uid, n);
  }

  @GetMapping("/workspaces/{wid}/invitations")
  Object invitations(
      Principal p,
      @PathVariable UUID wid,
      @RequestParam(required = false) String cursor,
      @RequestParam(required = false) Integer limit) {
    return service.invitations(actor(p), wid, cursor, limit);
  }

  @PostMapping("/workspaces/{wid}/invitations")
  @ResponseStatus(HttpStatus.CREATED)
  Object invite(
      Principal p,
      @PathVariable UUID wid,
      @RequestBody JsonNode n,
      @RequestHeader(value = "Idempotency-Key", required = false) String key) {
    return actions.run(
        actor(p),
        "/workspaces/" + wid + "/invitations",
        key,
        n,
        () -> policy.workspace(actor(p), wid, true, true),
        () -> service.invite(actor(p), wid, n));
  }

  @PostMapping("/workspaces/{wid}/invitations/{iid}/revoke")
  Object revoke(
      Principal p,
      @PathVariable UUID wid,
      @PathVariable UUID iid,
      @RequestBody JsonNode n,
      @RequestHeader(value = "Idempotency-Key", required = false) String key) {
    return actions.run(
        actor(p),
        "/workspaces/" + wid + "/invitations/" + iid + "/revoke",
        key,
        n,
        () -> policy.workspace(actor(p), wid, true, true),
        () -> service.revoke(actor(p), wid, iid, n));
  }

  @PostMapping("/invitations/accept")
  Object accept(
      Principal p,
      @RequestBody JsonNode n,
      @RequestHeader(value = "Idempotency-Key", required = false) String key) {
    return actions.run(
        actor(p),
        "/invitations/accept",
        key,
        n,
        () -> service.authorizeAccept(actor(p), n),
        () -> service.accept(actor(p), n));
  }
}
