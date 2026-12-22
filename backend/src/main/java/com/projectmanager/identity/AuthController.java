package com.projectmanager.identity;

import com.projectmanager.common.*;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class AuthController {
  public record Credentials(
      @NotBlank @Email @Size(max = 254) String email,
      @NotBlank @Size(min = 10, max = 72) String password) {}

  private final IdentityService identity;
  private final Store db;
  private final Policy policy;
  private final SecurityContextRepository contexts;
  private final CsrfTokenRepository csrf;
  private final Map<String, Deque<Long>> attempts = new ConcurrentHashMap<>();

  public AuthController(
      IdentityService identity,
      Store db,
      Policy policy,
      SecurityContextRepository contexts,
      CsrfTokenRepository csrf) {
    this.identity = identity;
    this.db = db;
    this.policy = policy;
    this.contexts = contexts;
    this.csrf = csrf;
  }

  private synchronized void rate(HttpServletRequest req) {
    long now = System.currentTimeMillis();
    attempts
        .entrySet()
        .removeIf(e -> e.getValue().isEmpty() || e.getValue().peekLast() < now - 60000);
    Deque<Long> q = attempts.computeIfAbsent(req.getRemoteAddr(), k -> new ArrayDeque<>());
    while (!q.isEmpty() && q.peekFirst() < now - 60000) q.removeFirst();
    if (q.size() >= 20) throw new ApiException(429, "RATE_LIMITED", "操作过于频繁，请稍后重试");
    q.addLast(now);
  }

  @GetMapping("/auth/csrf")
  public Map<String, String> csrf(CsrfToken token) {
    return Map.of("token", token.getToken(), "headerName", token.getHeaderName());
  }

  @PostMapping("/auth/register")
  @ResponseStatus(HttpStatus.CREATED)
  public Views.AccountView register(@Valid @RequestBody Credentials c, HttpServletRequest req) {
    rate(req);
    return identity.register(c.email, c.password);
  }

  @PostMapping("/auth/login")
  public Views.AccountView login(
      @Valid @RequestBody Credentials c, HttpServletRequest req, HttpServletResponse res) {
    rate(req);
    Account a = identity.authenticate(c.email, c.password);
    var authentication =
        UsernamePasswordAuthenticationToken.authenticated(a.id.toString(), null, List.of());
    new ChangeSessionIdAuthenticationStrategy().onAuthentication(authentication, req, res);
    var context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(authentication);
    SecurityContextHolder.setContext(context);
    contexts.saveContext(context, req, res);
    csrf.saveToken(null, req, res);
    return Views.account(a);
  }

  @PostMapping("/auth/logout")
  public Map<String, Boolean> logout(HttpServletRequest req, HttpServletResponse res) {
    var session = req.getSession(false);
    if (session != null) session.invalidate();
    SecurityContextHolder.clearContext();
    csrf.saveToken(null, req, res);
    return Map.of("success", true);
  }

  @GetMapping("/me")
  public Views.AccountView me(Principal principal) {
    UUID id = UUID.fromString(principal.getName());
    policy.account(id);
    return Views.account(db.get(Account.class, id));
  }
}
