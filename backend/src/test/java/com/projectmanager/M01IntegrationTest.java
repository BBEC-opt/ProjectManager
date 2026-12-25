package com.projectmanager;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.projectmanager.common.*;
import com.projectmanager.membership.*;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.*;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(
    properties = {
      "app.registration-enabled=true",
      "server.servlet.session.cookie.secure=false",
      "logging.level.root=WARN",
      "logging.level.org.hibernate.SQL=OFF",
      "debug=false",
      "trace=false"
    })
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class M01IntegrationTest {
  static EmbeddedPostgres postgres;

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) throws Exception {
    postgres = EmbeddedPostgres.builder().start();
    registry.add("spring.datasource.url", () -> postgres.getJdbcUrl("postgres", "postgres"));
    registry.add("spring.datasource.username", () -> "postgres");
    registry.add("spring.datasource.password", () -> "postgres");
  }

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired Store db;
  @Autowired TransactionTemplate tx;
  @Autowired Policy policy;
  @Autowired FakeResponsibilities fake;

  @TestConfiguration
  static class Adapters {
    @Bean
    FakeResponsibilities fakeResponsibilities(Store db) {
      return new FakeResponsibilities(db);
    }
  }

  static class FakeResponsibilities implements HandoverParticipant {
    final Store db;
    UUID project;
    boolean fail;

    FakeResponsibilities(Store db) {
      this.db = db;
    }

    public String module() {
      return "test-module";
    }

    public List<Responsibility> previewHandover(Context c) {
      return c.projectId().equals(project)
          ? List.of(new Responsibility("duty", "模拟必须交接的职责", 0, false))
          : List.of();
    }

    public void applyHandover(
        Context c, List<Responsibility> expected, Map<String, UUID> assignments) {
      if (!c.projectId().equals(project)) return;
      db.em().createNativeQuery("update test_duty set transferred=true where id=1").executeUpdate();
      if (fail) throw ApiException.conflict("模拟后续模块交接失败");
    }
  }

  @BeforeAll
  void testTable() {
    tx.executeWithoutResult(
        s ->
            db.em()
                .createNativeQuery(
                    "create table test_duty(id int primary key,transferred boolean not null)")
                .executeUpdate());
  }

  @AfterEach
  void resetAdapter() {
    fake.project = null;
    fake.fail = false;
  }

  record User(String id, String email, MockHttpSession session) {}

  record Result(int status, JsonNode body) {}

  ObjectNode node(String text) throws Exception {
    return (ObjectNode) json.readTree(text);
  }

  Result request(User user, String method, String path, JsonNode body, String key)
      throws Exception {
    var builder =
        switch (method) {
          case "POST" -> post(path);
          case "PATCH" -> patch(path);
          default -> get(path);
        };
    builder.session(user.session).contentType("application/json");
    if (!method.equals("GET")) {
      var csrf = mvc.perform(get("/api/v1/auth/csrf").session(user.session)).andReturn();
      JsonNode token = json.readTree(csrf.getResponse().getContentAsString());
      builder.header(token.get("headerName").asText(), token.get("token").asText());
      builder.content(body.toString());
      if (key != null) builder.header("Idempotency-Key", key);
    }
    var response = mvc.perform(builder).andReturn().getResponse();
    return new Result(response.getStatus(), json.readTree(response.getContentAsString()));
  }

  Result call(User user, String method, String path, String body) throws Exception {
    return request(user, method, "/api/v1" + path, node(body), UUID.randomUUID().toString());
  }

  JsonNode ok(User user, String method, String path, String body) throws Exception {
    Result r = call(user, method, path, body);
    assertThat(r.status).withFailMessage(r.body.toString()).isBetween(200, 201);
    return r.body;
  }

  User user() throws Exception {
    String email = UUID.randomUUID() + "@example.test";
    MockHttpSession session = new MockHttpSession();
    User temp = new User("", email, session);
    // Each account fixture represents a separate client, avoiding the deliberate per-IP throttle.
    JsonNode token =
        json.readTree(
            mvc.perform(get("/api/v1/auth/csrf").session(session))
                .andReturn()
                .getResponse()
                .getContentAsString());
    String credentials = "{\"email\":\"" + email + "\",\"password\":\"correct-password-123\"}";
    var reg =
        mvc.perform(
                post("/api/v1/auth/register")
                    .session(session)
                    .with(
                        r -> {
                          r.setRemoteAddr(email);
                          return r;
                        })
                    .header(token.get("headerName").asText(), token.get("token").asText())
                    .contentType("application/json")
                    .content(credentials))
            .andReturn();
    assertThat(reg.getResponse().getStatus()).isEqualTo(201);
    var login =
        mvc.perform(
                post("/api/v1/auth/login")
                    .session(session)
                    .with(
                        r -> {
                          r.setRemoteAddr(email);
                          return r;
                        })
                    .header(token.get("headerName").asText(), token.get("token").asText())
                    .contentType("application/json")
                    .content(credentials))
            .andReturn();
    assertThat(login.getResponse().getStatus()).isEqualTo(200);
    return new User(
        json.readTree(reg.getResponse().getContentAsString()).get("id").asText(),
        email,
        (MockHttpSession) login.getRequest().getSession());
  }

  String workspace(User u) throws Exception {
    return ok(u, "POST", "/workspaces", "{\"name\":\"研发空间\"}").get("id").asText();
  }

  JsonNode project(User u, String wid) throws Exception {
    return ok(
        u,
        "POST",
        "/workspaces/" + wid + "/projects",
        "{\"name\":\"M01 交付\",\"goal\":\"协作闭环\",\"timezone\":\"Asia/Shanghai\"}");
  }

  JsonNode invite(User admin, String wid, User target) throws Exception {
    return ok(
        admin,
        "POST",
        "/workspaces/" + wid + "/invitations",
        "{\"email\":\"" + target.email + "\",\"identityVerified\":true}");
  }

  void join(User admin, String wid, User target) throws Exception {
    JsonNode i = invite(admin, wid, target);
    ok(target, "POST", "/invitations/accept", "{\"token\":\"" + i.get("token").asText() + "\"}");
  }

  void add(User manager, String pid, User target, String role) throws Exception {
    ok(
        manager,
        "POST",
        "/projects/" + pid + "/members",
        "{\"accountId\":\"" + target.id + "\",\"role\":\"" + role + "\"}");
  }

  @Test
  void identityAndPrivateWorkspaceIsolation() throws Exception {
    User a = user(), b = user();
    String w = workspace(a);
    String pid = project(a, w).get("id").asText();
    assertThat(call(b, "GET", "/workspaces/" + w, "{}").status).isEqualTo(404);
    join(a, w, b);
    ok(a, "PATCH", "/workspaces/" + w + "/members/" + b.id, "{\"role\":\"ADMIN\",\"version\":0}");
    assertThat(call(b, "GET", "/projects/" + pid, "{}").status).isEqualTo(404);
    assertThat(ok(b, "GET", "/workspaces/" + w + "/projects", "{}").get("items")).isEmpty();
    assertThat(
            call(
                    b,
                    "POST",
                    "/projects/" + pid + "/members",
                    "{\"accountId\":\"" + b.id + "\",\"role\":\"MANAGER\"}")
                .status)
        .isEqualTo(404);
    assertThat(
            mvc.perform(
                    post("/api/v1/workspaces")
                        .session(a.session)
                        .contentType("application/json")
                        .content("{\"name\":\"blocked\"}"))
                .andReturn()
                .getResponse()
                .getStatus())
        .isEqualTo(403);
    ok(a, "POST", "/auth/logout", "{}");
    assertThat(call(a, "GET", "/me", "{}").status).isEqualTo(401);
  }

  @Test
  void invitationBindingReplayAndRevocation() throws Exception {
    User a = user(), b = user(), c = user();
    String w = workspace(a);
    JsonNode invite = invite(a, w, b);
    String token = invite.get("token").asText();
    assertThat(call(c, "POST", "/invitations/accept", "{\"token\":\"" + token + "\"}").status)
        .isEqualTo(403);
    ok(b, "POST", "/invitations/accept", "{\"token\":\"" + token + "\"}");
    ok(b, "POST", "/invitations/accept", "{\"token\":\"" + token + "\"}");
    assertThat(ok(a, "GET", "/workspaces/" + w + "/members", "{}").get("items")).hasSize(2);
    var change =
        ok(
            a,
            "POST",
            "/workspaces/" + w + "/membership-changes",
            "{\"targetId\":\"" + b.id + "\",\"changeType\":\"REMOVE\"}");
    ok(
        a,
        "POST",
        "/workspaces/" + w + "/membership-changes/" + change.get("id").asText() + "/confirm",
        "{\"version\":0,\"reason\":\"成员离开\"}");
    assertThat(call(b, "POST", "/invitations/accept", "{\"token\":\"" + token + "\"}").status)
        .isEqualTo(404);
    var second = invite(a, w, c);
    ok(
        a,
        "POST",
        "/workspaces/"
            + w
            + "/invitations/"
            + second.path("invitation").path("id").asText()
            + "/revoke",
        "{\"version\":0}");
    assertThat(
            call(
                    c,
                    "POST",
                    "/invitations/accept",
                    "{\"token\":\"" + second.path("token").asText() + "\"}")
                .status)
        .isEqualTo(409);
    String audit = ok(a, "GET", "/workspaces/" + w + "/audit", "{}").toString();
    assertThat(audit).doesNotContain(token, "passwordHash", "tokenHash");
  }

  @Test
  void roleChecksInputValidationAndConcurrentEdits() throws Exception {
    User a = user(), b = user(), outsider = user();
    String w = workspace(a);
    join(a, w, b);
    String pid = project(a, w).get("id").asText();
    add(a, pid, b, "VIEWER");
    assertThat(call(b, "PATCH", "/projects/" + pid, "{\"goal\":\"越权\",\"version\":0}").status)
        .isEqualTo(403);
    assertThat(
            call(
                    a,
                    "POST",
                    "/projects/" + pid + "/members",
                    "{\"accountId\":\"" + outsider.id + "\",\"role\":\"VIEWER\"}")
                .status)
        .isEqualTo(404);
    assertThat(
            call(
                    a,
                    "PATCH",
                    "/projects/" + pid,
                    "{\"startDate\":\"2026-12-30\",\"endDate\":\"2026-12-01\",\"version\":0}")
                .status)
        .isEqualTo(422);
    assertThat(
            call(a, "PATCH", "/projects/" + pid, "{\"status\":\"ARCHIVED\",\"version\":0}").status)
        .isEqualTo(422);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      var results =
          pool.invokeAll(
              List.of(
                  () ->
                      call(a, "PATCH", "/projects/" + pid, "{\"goal\":\"修改 A\",\"version\":0}")
                          .status,
                  () ->
                      call(a, "PATCH", "/projects/" + pid, "{\"goal\":\"修改 B\",\"version\":0}")
                          .status));
      assertThat(List.of(results.get(0).get(), results.get(1).get()))
          .containsExactlyInAnyOrder(200, 409);
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void milestonesArchiveLifecycleAndIdempotency() throws Exception {
    User a = user();
    String w = workspace(a);
    JsonNode p = project(a, w);
    String pid = p.get("id").asText(), path = "/api/v1/projects/" + pid + "/milestones";
    String key = UUID.randomUUID().toString();
    JsonNode body = node("{\"title\":\"首版\",\"completionCriteria\":\"验收通过\"}");
    Result first = request(a, "POST", path, body, key),
        replay = request(a, "POST", path, body, key);
    assertThat(first.body).isEqualTo(replay.body);
    assertThat(first.status).isEqualTo(201);
    assertThat(
            request(a, "POST", path, node("{\"title\":\"另一个\",\"completionCriteria\":\"通过\"}"), key)
                .status)
        .isEqualTo(409);
    String mid = first.body.get("id").asText();
    ok(
        a,
        "POST",
        "/projects/" + pid + "/milestones/" + mid + "/complete",
        "{\"version\":0,\"reason\":\"人工验收\",\"completionNote\":\"集成测试通过\"}");
    ok(
        a,
        "POST",
        "/projects/" + pid + "/milestones/" + mid + "/reopen",
        "{\"version\":1,\"reason\":\"新增验收条件\"}");
    JsonNode archived =
        ok(a, "POST", "/projects/" + pid + "/archive", "{\"version\":0,\"reason\":\"阶段完成\"}");
    assertThat(archived.get("lifecycleVersion").asInt()).isEqualTo(1);
    assertThat(
            call(a, "PATCH", "/projects/" + pid, "{\"version\":1,\"goal\":\"禁止\"}")
                .body
                .path("code")
                .asText())
        .isEqualTo("PROJECT_ARCHIVED");
    ok(a, "POST", "/projects/" + pid + "/restore", "{\"version\":1,\"reason\":\"开始新阶段\"}");
    assertThatThrownBy(
            () -> policy.requireLifecycle(UUID.fromString(a.id), UUID.fromString(pid), 0))
        .isInstanceOf(ApiException.class)
        .hasMessageContaining("生命周期");
    assertThat(ok(a, "GET", "/projects/" + pid + "/audit", "{}").toString())
        .contains("集成测试通过", "新增验收条件", "ProjectRestored");
  }

  @Test
  void lastAdminAndManagerCannotLeave() throws Exception {
    User a = user();
    String w = workspace(a), pid = project(a, w).path("id").asText();
    JsonNode c =
        ok(
            a,
            "POST",
            "/projects/" + pid + "/membership-changes",
            "{\"targetId\":\"" + a.id + "\",\"changeType\":\"REMOVE\"}");
    assertThat(
            call(
                    a,
                    "POST",
                    "/projects/"
                        + pid
                        + "/membership-changes/"
                        + c.path("id").asText()
                        + "/confirm",
                    "{\"version\":0,\"reason\":\"退出\"}")
                .body
                .path("code")
                .asText())
        .isEqualTo("LAST_MANAGER");
    JsonNode wc =
        ok(
            a,
            "POST",
            "/workspaces/" + w + "/membership-changes",
            "{\"targetId\":\""
                + a.id
                + "\",\"changeType\":\"DOWNGRADE\",\"targetRole\":\"MEMBER\"}");
    assertThat(
            call(
                    a,
                    "POST",
                    "/workspaces/"
                        + w
                        + "/membership-changes/"
                        + wc.path("id").asText()
                        + "/confirm",
                    "{\"version\":0,\"reason\":\"降权\"}")
                .body
                .path("code")
                .asText())
        .isEqualTo("LAST_ADMIN");
  }

  @Test
  void workspaceRemovalNeedsPrivateProjectConfirmation() throws Exception {
    User admin = user(), manager = user(), target = user();
    String w = workspace(admin);
    join(admin, w, manager);
    join(admin, w, target);
    String pid = project(manager, w).path("id").asText();
    add(manager, pid, target, "CONTRIBUTOR");
    JsonNode c =
        ok(
            admin,
            "POST",
            "/workspaces/" + w + "/membership-changes",
            "{\"targetId\":\"" + target.id + "\",\"changeType\":\"REMOVE\"}");
    String cid = c.path("id").asText();
    assertThat(c.toString()).doesNotContain("responsibilities", "ownerId", "M01 交付");
    assertThat(
            call(
                    admin,
                    "POST",
                    "/workspaces/" + w + "/membership-changes/" + cid + "/confirm",
                    "{\"version\":0,\"reason\":\"离开\"}")
                .body
                .path("code")
                .asText())
        .isEqualTo("HANDOVER_PENDING");
    assertThat(call(admin, "GET", "/projects/" + pid + "/membership-changes/" + cid, "{}").status)
        .isEqualTo(404);
    ok(
        manager,
        "POST",
        "/projects/" + pid + "/membership-changes/" + cid + "/confirm",
        "{\"version\":0,\"reason\":\"已核对职责\"}");
    ok(
        admin,
        "POST",
        "/workspaces/" + w + "/membership-changes/" + cid + "/confirm",
        "{\"version\":1,\"reason\":\"正式离开\"}");
    assertThat(call(target, "GET", "/projects/" + pid, "{}").status).isEqualTo(404);
    assertThat(call(target, "GET", "/workspaces/" + w, "{}").status).isEqualTo(404);
  }

  @Test
  void handoverFailureRollsBackAllModulesAndEvents() throws Exception {
    User a = user(), b = user();
    String w = workspace(a);
    join(a, w, b);
    String pid = project(a, w).path("id").asText();
    add(a, pid, b, "MANAGER");
    fake.project = UUID.fromString(pid);
    fake.fail = true;
    tx.executeWithoutResult(
        s ->
            db.em()
                .createNativeQuery(
                    "insert into test_duty values(1,false) on conflict(id) do update set"
                        + " transferred=false")
                .executeUpdate());
    JsonNode c =
        ok(
            a,
            "POST",
            "/projects/" + pid + "/membership-changes",
            "{\"targetId\":\"" + a.id + "\",\"changeType\":\"REMOVE\"}");
    String path = "/projects/" + pid + "/membership-changes/" + c.path("id").asText();
    ok(
        a,
        "PATCH",
        path,
        "{\"version\":0,\"newOwnerId\":\""
            + b.id
            + "\",\"assignments\":{\"test-module/duty\":\""
            + b.id
            + "\"}}");
    long events =
        tx.execute(
            s -> db.query(Long.class, "select count(e) from OutboxEvent e").getSingleResult());
    assertThat(call(a, "POST", path + "/confirm", "{\"version\":1,\"reason\":\"测试回滚\"}").status)
        .isEqualTo(409);
    Boolean transferred =
        tx.execute(
            s ->
                (Boolean)
                    db.em()
                        .createNativeQuery("select transferred from test_duty where id=1")
                        .getSingleResult());
    assertThat(transferred).isFalse();
    Long afterEvents =
        tx.execute(
            s -> db.query(Long.class, "select count(e) from OutboxEvent e").getSingleResult());
    assertThat(afterEvents).isEqualTo(events);
    assertThat(ok(a, "GET", "/projects/" + pid, "{}").path("ownerId").asText()).isEqualTo(a.id);
    assertThat(ok(a, "GET", path, "{}").path("status").asText()).isEqualTo("PENDING");
    fake.fail = false;
    ok(a, "POST", path + "/confirm", "{\"version\":1,\"reason\":\"交接成功\"}");
    assertThat(call(a, "GET", "/projects/" + pid, "{}").status).isEqualTo(404);
    assertThat(ok(b, "GET", "/projects/" + pid, "{}").path("ownerId").asText()).isEqualTo(b.id);
  }

  @Test
  void simultaneousAdminDowngradesPreserveOneAdmin() throws Exception {
    User a = user(), b = user();
    String w = workspace(a);
    join(a, w, b);
    ok(a, "PATCH", "/workspaces/" + w + "/members/" + b.id, "{\"version\":0,\"role\":\"ADMIN\"}");
    String ca =
        ok(
                a,
                "POST",
                "/workspaces/" + w + "/membership-changes",
                "{\"targetId\":\""
                    + a.id
                    + "\",\"changeType\":\"DOWNGRADE\",\"targetRole\":\"MEMBER\"}")
            .path("id")
            .asText();
    String cb =
        ok(
                b,
                "POST",
                "/workspaces/" + w + "/membership-changes",
                "{\"targetId\":\""
                    + b.id
                    + "\",\"changeType\":\"DOWNGRADE\",\"targetRole\":\"MEMBER\"}")
            .path("id")
            .asText();
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      var results =
          pool.invokeAll(
              List.of(
                  () ->
                      call(
                              a,
                              "POST",
                              "/workspaces/" + w + "/membership-changes/" + ca + "/confirm",
                              "{\"version\":0,\"reason\":\"交接\"}")
                          .status,
                  () ->
                      call(
                              b,
                              "POST",
                              "/workspaces/" + w + "/membership-changes/" + cb + "/confirm",
                              "{\"version\":0,\"reason\":\"交接\"}")
                          .status));
      assertThat(List.of(results.get(0).get(), results.get(1).get()))
          .containsExactlyInAnyOrder(200, 409);
    } finally {
      pool.shutdownNow();
    }
    Long count =
        tx.execute(
            s ->
                db.query(
                        Long.class,
                        "select count(m) from WorkspaceMember m where m.workspaceId=:w and"
                            + " m.role='ADMIN' and m.status='ACTIVE'",
                        "w",
                        UUID.fromString(w))
                    .getSingleResult());
    assertThat(count).isEqualTo(1);
  }

  @Test
  void staleHandoverAndArchivedRevocation() throws Exception {
    User a = user(), b = user();
    String w = workspace(a);
    join(a, w, b);
    String pid = project(a, w).path("id").asText();
    add(a, pid, b, "CONTRIBUTOR");
    String path =
        "/projects/"
            + pid
            + "/membership-changes/"
            + ok(
                    a,
                    "POST",
                    "/projects/" + pid + "/membership-changes",
                    "{\"targetId\":\""
                        + b.id
                        + "\",\"changeType\":\"DOWNGRADE\",\"targetRole\":\"VIEWER\"}")
                .path("id")
                .asText();
    ok(a, "POST", "/projects/" + pid + "/archive", "{\"version\":0,\"reason\":\"归档\"}");
    assertThat(
            call(a, "POST", path + "/confirm", "{\"version\":0,\"reason\":\"确认\"}")
                .body
                .path("code")
                .asText())
        .isEqualTo("HANDOVER_STALE");
    ok(a, "PATCH", path, "{\"version\":0,\"assignments\":{}}");
    ok(a, "POST", path + "/confirm", "{\"version\":1,\"reason\":\"归档中撤销写权限\"}");
    assertThat(ok(b, "GET", "/projects/" + pid, "{}").path("role").asText()).isEqualTo("VIEWER");
  }

  @Test
  void invitationExpiryPaginationAndDatabaseTenantConstraint() throws Exception {
    User a = user(), b = user();
    String w = workspace(a), other = workspace(a);
    JsonNode i = invite(a, w, b);
    UUID iid = UUID.fromString(i.path("invitation").path("id").asText());
    tx.executeWithoutResult(
        s ->
            db.get(com.projectmanager.workspace.Invitation.class, iid).expiresAt =
                java.time.Instant.now().minusSeconds(1));
    assertThat(
            call(
                    b,
                    "POST",
                    "/invitations/accept",
                    "{\"token\":\"" + i.path("token").asText() + "\"}")
                .body
                .path("code")
                .asText())
        .isEqualTo("INVITATION_UNAVAILABLE");
    assertThat(
            ok(a, "GET", "/workspaces/" + w + "/invitations", "{}")
                .path("items")
                .get(0)
                .path("status")
                .asText())
        .isEqualTo("EXPIRED");
    JsonNode page = ok(a, "GET", "/workspaces?limit=1", "{}");
    assertThat(page.path("items")).hasSize(1);
    JsonNode next =
        ok(a, "GET", "/workspaces?limit=1&cursor=" + page.path("nextCursor").asText(), "{}");
    assertThat(next.path("items")).hasSize(1);
    assertThat(next.path("items").get(0).path("id"))
        .isNotEqualTo(page.path("items").get(0).path("id"));
    assertThat(call(a, "GET", "/workspaces?limit=101", "{}").status).isEqualTo(422);
    String pid = project(a, w).path("id").asText();
    assertThatThrownBy(
            () ->
                tx.executeWithoutResult(
                    s -> {
                      var m = new com.projectmanager.project.ProjectMember();
                      m.workspaceId = UUID.fromString(other);
                      m.projectId = UUID.fromString(pid);
                      m.accountId = UUID.fromString(b.id);
                      m.role = "VIEWER";
                      m.status = "ACTIVE";
                      db.add(m);
                      db.flush();
                    }))
        .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
  }

  @Test
  void outboxRetriesAndDeduplicatesPerConsumer() throws Exception {
    UUID id =
        tx.execute(
            s -> {
              OutboxEvent event = new OutboxEvent();
              event.actorId = UUID.randomUUID();
              event.action = "TestEvent";
              event.payload = "{}";
              event.createdAt = java.time.Instant.EPOCH;
              event.nextAttemptAt = java.time.Instant.EPOCH;
              db.add(event);
              return event.id;
            });
    java.util.concurrent.atomic.AtomicInteger calls =
        new java.util.concurrent.atomic.AtomicInteger();
    OutboxConsumer consumer =
        new OutboxConsumer() {
          public String name() {
            return "test-consumer";
          }

          public void accept(UUID eventId, String payload) {
            if (eventId.equals(id) && calls.incrementAndGet() == 1)
              throw new IllegalStateException("temporary failure");
          }
        };
    OutboxDispatcher dispatcher = new OutboxDispatcher(db, List.of(consumer), tx);
    dispatcher.dispatch();
    Integer attempts = tx.execute(s -> db.get(OutboxEvent.class, id).attempts);
    assertThat(attempts).isEqualTo(1);
    tx.executeWithoutResult(
        s -> db.get(OutboxEvent.class, id).nextAttemptAt = java.time.Instant.EPOCH);
    dispatcher.dispatch();
    dispatcher.dispatch();
    assertThat(calls).hasValue(2);
    Long delivered =
        tx.execute(
            s ->
                db.query(
                        Long.class,
                        "select count(d) from EventDelivery d where d.eventId=:e",
                        "e",
                        id)
                    .getSingleResult());
    assertThat(delivered).isEqualTo(1);
    java.time.Instant published = tx.execute(s -> db.get(OutboxEvent.class, id).publishedAt);
    assertThat(published).isNotNull();
  }

  List<String> pageIds(User user, String path) throws Exception {
    List<String> ids = new ArrayList<>();
    Set<String> cursors = new HashSet<>();
    String cursor = "";
    do {
      JsonNode page =
          ok(
              user,
              "GET",
              path
                  + (path.contains("?") ? "&" : "?")
                  + "limit=3"
                  + (cursor.isEmpty() ? "" : "&cursor=" + cursor),
              "{}");
      assertThat(page.path("items").size()).isLessThanOrEqualTo(3);
      page.path("items").forEach(item -> ids.add(item.path("id").asText()));
      if (page.path("nextCursor").isNull()) break;
      assertThat(page.path("items")).hasSize(3);
      cursor = page.path("nextCursor").asText();
      assertThat(cursors.add(cursor)).isTrue();
    } while (true);
    assertThat(ids).doesNotHaveDuplicates();
    return ids;
  }

  @Test
  void handoverPaginationFiltersBeforeLimitingAndBoundsEntityLoads() throws Exception {
    User admin = user(), member = user(), other = user();
    String w = workspace(admin), elsewhere = workspace(admin);
    join(admin, w, member);
    join(admin, w, other);
    String pid = project(admin, w).path("id").asText();
    String privatePid = project(admin, w).path("id").asText();
    add(admin, pid, member, "CONTRIBUTOR");
    List<String> projectAll = new ArrayList<>(), projectOwn = new ArrayList<>();
    List<String> workspaceAll = new ArrayList<>(), workspaceOwn = new ArrayList<>();
    tx.executeWithoutResult(
        s -> {
          for (int i = 1; i <= 48; i++) {
            MembershipChange c = new MembershipChange();
            c.id = new UUID(0, i);
            c.workspaceId = UUID.fromString(i == 48 ? elsewhere : w);
            c.projectId = i % 2 == 0 || i == 48 ? null : UUID.fromString(pid);
            c.targetId = UUID.fromString(i % 7 == 0 ? member.id : other.id);
            c.requestedBy = UUID.fromString(i % 5 == 0 ? member.id : admin.id);
            c.changeType = "REMOVE";
            c.status = "PENDING";
            String scope = i % 3 == 0 ? privatePid : pid;
            c.plan = "{\"projects\":{\"" + scope + "\":{\"projectId\":\"" + scope + "\"}}}";
            db.add(c);
            if (i == 48) continue;
            boolean own = i % 5 == 0 || i % 7 == 0;
            if (scope.equals(pid)) {
              projectAll.add(c.id.toString());
              if (own) projectOwn.add(c.id.toString());
            }
            if (c.projectId == null) {
              workspaceAll.add(c.id.toString());
              if (own) workspaceOwn.add(c.id.toString());
            }
          }
        });
    var statistics =
        db.em()
            .getEntityManagerFactory()
            .unwrap(org.hibernate.SessionFactory.class)
            .getStatistics();
    statistics.setStatisticsEnabled(true);
    try {
      long before = statistics.getEntityStatistics(MembershipChange.class.getName()).getLoadCount();
      ok(member, "GET", "/projects/" + pid + "/membership-changes?limit=3", "{}");
      assertThat(
              statistics.getEntityStatistics(MembershipChange.class.getName()).getLoadCount()
                  - before)
          .isEqualTo(4);
    } finally {
      statistics.setStatisticsEnabled(false);
    }
    assertThat(pageIds(member, "/projects/" + pid + "/membership-changes")).isEqualTo(projectOwn);
    assertThat(pageIds(admin, "/projects/" + pid + "/membership-changes")).isEqualTo(projectAll);
    assertThat(pageIds(member, "/workspaces/" + w + "/membership-changes")).isEqualTo(workspaceOwn);
    assertThat(pageIds(admin, "/workspaces/" + w + "/membership-changes")).isEqualTo(workspaceAll);
    assertThat(call(member, "GET", "/projects/" + privatePid + "/membership-changes", "{}").status)
        .isEqualTo(404);
  }

  @Test
  void projectSearchPaginatesWithinStatusAndAccessScope() throws Exception {
    User a = user(), b = user();
    String w = workspace(a), path = "/workspaces/" + w + "/projects";
    join(a, w, b);
    List<String> active = new ArrayList<>();
    String archived = null;
    for (int i = 0; i < 5; i++) {
      String id =
          ok(
                  a,
                  "POST",
                  path,
                  "{\"name\":\"Plan 100%_! " + i + "\",\"goal\":\"分页\",\"timezone\":\"UTC\"}")
              .path("id")
              .asText();
      if (i == 0) {
        archived = id;
        ok(a, "POST", "/projects/" + id + "/archive", "{\"version\":0,\"reason\":\"归档\"}");
      } else active.add(id);
    }
    ok(a, "POST", path, "{\"name\":\"Plan 100xx!\",\"goal\":\"不匹配\",\"timezone\":\"UTC\"}");
    ok(b, "POST", path, "{\"name\":\"Plan 100%_! private\",\"goal\":\"私有\",\"timezone\":\"UTC\"}");
    String search = "&search=PLAN 100%_!";
    assertThat(pageIds(a, path + "?status=ACTIVE" + search))
        .containsExactlyInAnyOrderElementsOf(active);
    assertThat(pageIds(a, path + "?status=ARCHIVED" + search)).containsExactly(archived);
    assertThat(pageIds(a, path + "?search=missing")).isEmpty();
    assertThat(call(a, "GET", path + "?search=" + "x".repeat(151), "{}").status).isEqualTo(422);
  }

  @Test
  void auditPaginationKeepsNewestFirstAcrossEqualTimestamps() throws Exception {
    User a = user();
    String w = workspace(a), pid = project(a, w).path("id").asText();
    tx.executeWithoutResult(
        s -> {
          for (int i = 1; i <= 12; i++) {
            AuditLog entry = new AuditLog();
            entry.id = new UUID(0, i);
            entry.actorId = UUID.fromString(a.id);
            entry.workspaceId = UUID.fromString(w);
            entry.projectId = i % 2 == 0 ? UUID.fromString(pid) : null;
            entry.createdAt = java.time.Instant.parse("2100-01-01T00:00:00Z").minusSeconds(i / 5);
            entry.action = "PaginationTest";
            entry.payload = "{}";
            db.add(entry);
          }
        });
    assertThat(pageIds(a, "/projects/" + pid + "/audit"))
        .startsWith(
            new UUID(0, 4).toString(),
            new UUID(0, 2).toString(),
            new UUID(0, 8).toString(),
            new UUID(0, 6).toString(),
            new UUID(0, 12).toString(),
            new UUID(0, 10).toString());
    assertThat(pageIds(a, "/workspaces/" + w + "/audit"))
        .startsWith(
            new UUID(0, 3).toString(),
            new UUID(0, 1).toString(),
            new UUID(0, 9).toString(),
            new UUID(0, 7).toString(),
            new UUID(0, 5).toString(),
            new UUID(0, 11).toString());
    String cursor =
        ok(a, "GET", "/projects/" + pid + "/audit?limit=1", "{}").path("nextCursor").asText();
    assertThat(call(a, "GET", "/workspaces/" + w + "/audit?cursor=" + cursor, "{}").status)
        .isEqualTo(422);
  }

  @Test
  void idempotentProjectCreationCannotRevealProjectAfterRemoval() throws Exception {
    User a = user(), b = user();
    String w = workspace(a);
    join(a, w, b);
    String key = UUID.randomUUID().toString();
    JsonNode body = node("{\"name\":\"私有项目\",\"goal\":\"保护访问范围\",\"timezone\":\"UTC\"}");
    String pid =
        request(a, "POST", "/api/v1/workspaces/" + w + "/projects", body, key)
            .body
            .path("id")
            .asText();
    add(a, pid, b, "MANAGER");
    String path =
        "/projects/"
            + pid
            + "/membership-changes/"
            + ok(
                    a,
                    "POST",
                    "/projects/" + pid + "/membership-changes",
                    "{\"targetId\":\"" + a.id + "\",\"changeType\":\"REMOVE\"}")
                .path("id")
                .asText();
    ok(a, "PATCH", path, "{\"version\":0,\"newOwnerId\":\"" + b.id + "\",\"assignments\":{}}");
    ok(a, "POST", path + "/confirm", "{\"version\":1,\"reason\":\"已交接\"}");
    assertThat(request(a, "POST", "/api/v1/workspaces/" + w + "/projects", body, key).status)
        .isEqualTo(404);
  }
}
