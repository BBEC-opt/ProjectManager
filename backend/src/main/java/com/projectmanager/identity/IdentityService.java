package com.projectmanager.identity;

import com.projectmanager.common.*;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class IdentityService {
  private final Store db;
  private final PasswordEncoder encoder;
  private final boolean registration;
  private final String dummy;

  public IdentityService(
      Store db,
      PasswordEncoder encoder,
      @Value("${app.registration-enabled}") boolean registration) {
    this.db = db;
    this.encoder = encoder;
    this.registration = registration;
    dummy = encoder.encode("invalid-account-password");
  }

  public static String email(String email) {
    return email.trim().toLowerCase(Locale.ROOT);
  }

  public Views.AccountView register(String email, String password) {
    if (!registration) throw new ApiException(403, "REGISTRATION_DISABLED", "注册未开放，请联系部署管理员");
    if (password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72)
      throw ApiException.invalid("password", "密码 UTF-8 长度不能超过 72 字节");
    String normalized = email(email);
    if (db.one(Account.class, "select a from Account a where a.email=:e", "e", normalized)
        .isPresent()) throw ApiException.conflict("此邮箱已注册");
    Account a = new Account();
    a.email = normalized;
    a.passwordHash = encoder.encode(password);
    a.status = "ACTIVE";
    db.add(a);
    db.flush();
    return Views.account(a);
  }

  public Account authenticate(String email, String password) {
    Account a =
        db.one(Account.class, "select a from Account a where a.email=:e", "e", email(email))
            .orElse(null);
    boolean valid = encoder.matches(password, a == null ? dummy : a.passwordHash);
    if (!valid || a == null || !a.status.equals("ACTIVE"))
      throw new ApiException(401, "INVALID_CREDENTIALS", "邮箱或密码错误");
    return a;
  }
}
