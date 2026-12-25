package com.projectmanager.project;

import com.fasterxml.jackson.databind.JsonNode;
import com.projectmanager.common.*;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class ProjectController {
  private final ProjectService service;
  private final Policy policy;
  private final Actions actions;

  public ProjectController(ProjectService service, Policy policy, Actions actions) {
    this.service = service;
    this.policy = policy;
    this.actions = actions;
  }

  private UUID actor(Principal p) {
    return UUID.fromString(p.getName());
  }

  @GetMapping("/workspaces/{wid}/projects")
  Object list(
      Principal p,
      @PathVariable UUID wid,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) String search,
      @RequestParam(required = false) String cursor,
      @RequestParam(required = false) Integer limit) {
    return service.list(actor(p), wid, status, search, cursor, limit);
  }

  @PostMapping("/workspaces/{wid}/projects")
  @ResponseStatus(HttpStatus.CREATED)
  Object create(
      Principal p,
      @PathVariable UUID wid,
      @RequestBody JsonNode n,
      @RequestHeader(value = "Idempotency-Key", required = false) String key) {
    return actions.run(
        actor(p),
        "/workspaces/" + wid + "/projects",
        key,
        n,
        () -> policy.workspace(actor(p), wid, false, true),
        () -> service.create(actor(p), wid, n));
  }

  @GetMapping("/projects/{pid}")
  Object get(Principal p, @PathVariable UUID pid) {
    return service.get(actor(p), pid);
  }

  @PatchMapping("/projects/{pid}")
  Object update(Principal p, @PathVariable UUID pid, @RequestBody JsonNode n) {
    return service.update(actor(p), pid, n);
  }

  @GetMapping("/projects/{pid}/members")
  Object members(
      Principal p,
      @PathVariable UUID pid,
      @RequestParam(required = false) String cursor,
      @RequestParam(required = false) Integer limit) {
    return service.members(actor(p), pid, cursor, limit);
  }

  @GetMapping("/projects/{pid}/member-candidates")
  Object candidates(
      Principal p,
      @PathVariable UUID pid,
      @RequestParam(required = false) String search,
      @RequestParam(required = false) String cursor,
      @RequestParam(required = false) Integer limit) {
    return service.candidates(actor(p), pid, search, cursor, limit);
  }

  @PostMapping("/projects/{pid}/members")
  @ResponseStatus(HttpStatus.CREATED)
  Object addMember(
      Principal p,
      @PathVariable UUID pid,
      @RequestBody JsonNode n,
      @RequestHeader(value = "Idempotency-Key", required = false) String key) {
    return actions.run(
        actor(p),
        "/projects/" + pid + "/members",
        key,
        n,
        () -> policy.project(actor(p), pid, true, true, false),
        () -> service.addMember(actor(p), pid, n));
  }

  @PatchMapping("/projects/{pid}/members/{uid}")
  Object role(
      Principal p, @PathVariable UUID pid, @PathVariable UUID uid, @RequestBody JsonNode n) {
    return service.role(actor(p), pid, uid, n);
  }

  @PostMapping("/projects/{pid}/transfer-owner")
  Object transfer(
      Principal p,
      @PathVariable UUID pid,
      @RequestBody JsonNode n,
      @RequestHeader(value = "Idempotency-Key", required = false) String key) {
    return action(p, pid, "transfer-owner", key, n, true, () -> service.transfer(actor(p), pid, n));
  }

  @PostMapping("/projects/{pid}/archive")
  Object archive(
      Principal p,
      @PathVariable UUID pid,
      @RequestBody JsonNode n,
      @RequestHeader(value = "Idempotency-Key", required = false) String key) {
    return action(p, pid, "archive", key, n, true, () -> service.lifecycle(actor(p), pid, true, n));
  }

  @PostMapping("/projects/{pid}/restore")
  Object restore(
      Principal p,
      @PathVariable UUID pid,
      @RequestBody JsonNode n,
      @RequestHeader(value = "Idempotency-Key", required = false) String key) {
    return action(
        p, pid, "restore", key, n, true, () -> service.lifecycle(actor(p), pid, false, n));
  }

  @GetMapping("/projects/{pid}/milestones")
  Object milestones(
      Principal p,
      @PathVariable UUID pid,
      @RequestParam(required = false) String cursor,
      @RequestParam(required = false) Integer limit) {
    return service.milestones(actor(p), pid, cursor, limit);
  }

  @PostMapping("/projects/{pid}/milestones")
  @ResponseStatus(HttpStatus.CREATED)
  Object milestone(
      Principal p,
      @PathVariable UUID pid,
      @RequestBody JsonNode n,
      @RequestHeader(value = "Idempotency-Key", required = false) String key) {
    return action(
        p, pid, "milestones", key, n, false, () -> service.saveMilestone(actor(p), pid, null, n));
  }

  @PatchMapping("/projects/{pid}/milestones/{mid}")
  Object milestoneUpdate(
      Principal p, @PathVariable UUID pid, @PathVariable UUID mid, @RequestBody JsonNode n) {
    return service.saveMilestone(actor(p), pid, mid, n);
  }

  @PostMapping("/projects/{pid}/milestones/{mid}/complete")
  Object complete(
      Principal p,
      @PathVariable UUID pid,
      @PathVariable UUID mid,
      @RequestBody JsonNode n,
      @RequestHeader(value = "Idempotency-Key", required = false) String key) {
    return action(
        p,
        pid,
        "milestones/" + mid + "/complete",
        key,
        n,
        false,
        () -> service.milestoneAction(actor(p), pid, mid, true, n));
  }

  @PostMapping("/projects/{pid}/milestones/{mid}/reopen")
  Object reopen(
      Principal p,
      @PathVariable UUID pid,
      @PathVariable UUID mid,
      @RequestBody JsonNode n,
      @RequestHeader(value = "Idempotency-Key", required = false) String key) {
    return action(
        p,
        pid,
        "milestones/" + mid + "/reopen",
        key,
        n,
        false,
        () -> service.milestoneAction(actor(p), pid, mid, false, n));
  }

  private JsonNode action(
      Principal p,
      UUID pid,
      String name,
      String key,
      JsonNode n,
      boolean archived,
      java.util.function.Supplier<?> fn) {
    return actions.run(
        actor(p),
        "/projects/" + pid + "/" + name,
        key,
        n,
        () -> policy.project(actor(p), pid, true, true, archived),
        fn);
  }
}
