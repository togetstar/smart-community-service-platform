package community.account;

import community.common.ApiErrorHandler;
import community.common.ApiException;
import community.common.RequestAccess;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

@RestController
class AccountController {
    private static final String COOKIE = "community_session";
    private final VerificationService verification;
    private final AccountService accounts;
    private final RequestAccess access;
    private final boolean secure;

    AccountController(VerificationService verification, AccountService accounts, RequestAccess access,
                      @Value("${account.secure-cookie:true}") boolean secure) {
        this.verification = verification;
        this.accounts = accounts;
        this.access = access;
        this.secure = secure;
    }

    private String email(Map<String,Object> body, String... fields) {
        if (!body.keySet().equals(Set.of(fields)) || !(body.get("email") instanceof String value))
            throw ApiException.invalid();
        String email = value.strip().toLowerCase(Locale.ROOT);
        if (email.length() > 254 || !email.matches("[a-z0-9_+.-]+@qq[.]com") ||
                email.startsWith(".") || email.contains("..") || email.contains(".@"))
            throw ApiException.invalid();
        return email;
    }

    @GetMapping("/community-policy")
    Map<String,String> policy() {
        return Map.of("publicationRules", "请发布真实、友善的校园内容。禁止骚扰、广告和泄露他人隐私。",
                "reportingInstructions", "发现违规帖子或评论，请使用内容旁的举报入口并说明原因。",
                "profileUseNotice", "QQ 邮箱用于验证和登录，不公开展示。昵称和头像可用于展示发帖、评论等互动身份。");
    }

    @PostMapping("/account-verification-codes")
    ResponseEntity<Map<String,String>> send(@RequestBody Map<String,Object> body) {
        verification.send(email(body, "email"));
        return ResponseEntity.accepted().body(Map.of("status", "ACCEPTED"));
    }

    @PostMapping("/accounts")
    ResponseEntity<AccountService.Opened> open(@RequestBody Map<String,Object> body) {
        String email = email(body, "email", "verificationCode", "rulesConfirmed");
        if (!(body.get("verificationCode") instanceof String code) || !code.matches("[0-9]{6}")
                || !(body.get("rulesConfirmed") instanceof Boolean confirmed)) throw ApiException.invalid();
        if (!confirmed) throw new ApiException(400, "RULES_CONFIRMATION_REQUIRED", "请阅读并确认社区规则");
        return ResponseEntity.status(201).body(verification.open(email, code));
    }

    private ResponseCookie cookie(String token) {
        var builder = ResponseCookie.from(COOKIE, token).path("/").httpOnly(true).secure(secure).sameSite("Lax");
        if (token.isEmpty()) builder.maxAge(0);
        return builder.build();
    }

    @PostMapping("/auth/login")
    ResponseEntity<AccountService.Login> login(@RequestBody Map<String,Object> body) {
        String email = email(body, "email", "password");
        if (!(body.get("password") instanceof String password) || password.isEmpty() ||
                password.codePointCount(0, password.length()) > 256) throw ApiException.invalid();
        String token = accounts.newToken();
        var login = accounts.login(email, password, token);
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie(token).toString()).body(login);
    }

    @PostMapping("/auth/logout")
    ResponseEntity<Void> logout(@CookieValue(name=COOKIE, required=false) String token) {
        accounts.logout(token);
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("").toString()).build();
    }

    @GetMapping("/me/profile")
    AccountService.Profile profile() {
        return accounts.profile(access.required());
    }

    @ExceptionHandler({org.springframework.dao.DataAccessException.class,
            org.springframework.transaction.TransactionException.class, IllegalStateException.class})
    ResponseEntity<ApiErrorHandler.ErrorResponse> storageFailure() {
        return ResponseEntity.internalServerError().body(
                new ApiErrorHandler.ErrorResponse("INTERNAL_ERROR", "服务暂时不可用，请稍后重试"));
    }
}
