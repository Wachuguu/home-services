package com.tasker.account;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.tasker.account.AccountService.Login;
import com.tasker.account.Attempts.Source;
import com.tasker.model.UserRole;
import com.tasker.security.UserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

/**
 * The website sends "X-Client: web" and gets its refresh token in a cookie that page scripts cannot read.
 * The cookie only counts together with that header, which another website cannot send.
 * The Android app gets the token in the answer and keeps it in the phone's protected storage.
 */
@RestController
@RequestMapping("/api/v1")
public class AuthController {

    private static final String COOKIE = "refresh";

    record Register(@NotBlank(message = "Enter your name.") @Size(max = 100, message = "Use up to 100 characters.") String fullName,
                    @NotBlank(message = "Enter your phone number.") String phoneNumber,
                    @NotBlank(message = "Choose a password.") String password,
                    @NotNull(message = "Choose client or provider.") UserRole role,
                    @Size(max = 200) String deviceId) {}

    record PasswordLogin(@NotBlank(message = "Enter your phone number.") String phoneNumber,
                         @NotBlank(message = "Enter your password.") String password,
                         @Size(max = 200) String deviceId) {}

    record CodeLogin(@NotNull UUID challengeId, @NotBlank(message = "Enter the code.") String code) {}

    record Code(@NotBlank(message = "Enter the code.") String code) {}

    record Reset(@NotBlank(message = "Enter your phone number.") String phoneNumber) {}

    record NewPassword(@NotBlank(message = "Enter your phone number.") String phoneNumber,
                       @NotBlank(message = "Enter the code.") String code,
                       @NotBlank(message = "Choose a password.") String newPassword,
                       @Size(max = 200) String deviceId) {}

    record PayoutNumber(@NotBlank(message = "Enter the M-Pesa number.") String phoneNumber,
                        @NotBlank(message = "Enter your password.") String password, String code) {}

    record Refresh(String refreshToken) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record LoggedIn(String accessToken, String refreshToken, UUID userId, UserRole role, String fullName) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record CodeNeeded(String next, UUID challengeId, String setupKey, String setupLink) {}

    private final AccountService accounts;
    private final Sessions sessions;

    public AuthController(AccountService accounts, Sessions sessions) {
        this.accounts = accounts;
        this.sessions = sessions;
    }

    @PostMapping("/auth/register")
    ResponseEntity<Object> register(@RequestBody @Valid Register body, HttpServletRequest request) {
        return answer(HttpStatus.CREATED, accounts.register(body.fullName(), body.phoneNumber(), body.password(),
                body.role(), source(request, body.deviceId())), request);
    }

    @PostMapping("/auth/login")
    ResponseEntity<Object> login(@RequestBody @Valid PasswordLogin body, HttpServletRequest request) {
        return answer(HttpStatus.OK, accounts.login(body.phoneNumber(), body.password(),
                source(request, body.deviceId())), request);
    }

    @PostMapping("/auth/login/code")
    ResponseEntity<Object> loginWithCode(@RequestBody @Valid CodeLogin body, HttpServletRequest request) {
        return answer(HttpStatus.OK, accounts.loginWithCode(body.challengeId(), body.code(), source(request, null)), request);
    }

    @PostMapping("/auth/refresh")
    ResponseEntity<Object> refresh(@RequestBody(required = false) Refresh body, HttpServletRequest request,
                                   @CookieValue(name = COOKIE, required = false) String cookie) {
        Sessions.Tokens tokens = sessions.renew(refreshToken(body, request, cookie));
        return withCookie(ResponseEntity.ok(), tokens.refreshToken(), request)
                .body(new LoggedIn(tokens.accessToken(), isWebsite(request) ? null : tokens.refreshToken(), null, null, null));
    }

    @PostMapping("/auth/logout")
    ResponseEntity<Void> logout(@AuthenticationPrincipal UserPrincipal person, @RequestBody(required = false) Refresh body,
                                HttpServletRequest request, @CookieValue(name = COOKIE, required = false) String cookie) {
        if (person != null) {
            sessions.end(person.getSessionId());
        }
        String token = refreshToken(body, request, cookie);
        if (token != null) {
            sessions.endByRefreshToken(token);
        }
        return withCookie(ResponseEntity.noContent(), "", request).build();
    }

    @PostMapping("/auth/password-reset")
    ResponseEntity<Map<String, String>> askForReset(@RequestBody @Valid Reset body, HttpServletRequest request) {
        accounts.askForReset(body.phoneNumber(), source(request, null));
        return ResponseEntity.accepted().body(Map.of("message", "If this number has an account, we have sent a code to it."));
    }

    @PostMapping("/auth/password-reset/confirm")
    ResponseEntity<Void> reset(@RequestBody @Valid NewPassword body, HttpServletRequest request) {
        accounts.reset(body.phoneNumber(), body.code(), body.newPassword(), source(request, body.deviceId()));
        return ResponseEntity.noContent().build();
    }

    /** 202: a code is on its way. 204: this phone was verified before. */
    @PostMapping("/me/phone/code")
    ResponseEntity<Void> sendPhoneCode(@AuthenticationPrincipal UserPrincipal person, HttpServletRequest request) {
        return accounts.sendPhoneCode(person.getId(), source(request, null))
                ? ResponseEntity.accepted().build() : ResponseEntity.noContent().build();
    }

    @PostMapping("/me/phone/verify")
    ResponseEntity<Void> verifyPhone(@AuthenticationPrincipal UserPrincipal person, @RequestBody @Valid Code body) {
        accounts.verifyPhone(person.getId(), body.code());
        return ResponseEntity.noContent().build();
    }

    /** 202: a code is on its way, so send the same again with the code. 200: changed. */
    @PutMapping("/me/payout-number")
    ResponseEntity<Void> payoutNumber(@AuthenticationPrincipal UserPrincipal person, @RequestBody @Valid PayoutNumber body, HttpServletRequest request) {
        return accounts.changePayoutNumber(person.getId(), body.phoneNumber(), body.password(), body.code(), source(request, null))
                ? ResponseEntity.ok().build() : ResponseEntity.accepted().build();
    }

    /** The website gets its long login in a cookie that scripts cannot read. */
    public static ResponseEntity<Object> answer(HttpStatus done, Login login, HttpServletRequest request) {
        if (login.next() != null) {
            AccountService.NextStep next = login.next();
            String code = next.code() == Codes.Purpose.LOGIN ? "SMS_CODE" : next.code().name();
            return ResponseEntity.accepted().body(new CodeNeeded(code, next.challengeId(), next.setupKey(), next.setupLink()));
        }
        String refresh = login.tokens().refreshToken();
        return withCookie(ResponseEntity.status(done), refresh, request)
                .body(new LoggedIn(login.tokens().accessToken(), isWebsite(request) ? null : refresh,
                        login.user().getId(), login.user().getRole(), login.user().getFullName()));
    }

    private static ResponseEntity.BodyBuilder withCookie(ResponseEntity.HeadersBuilder<?> answer, String token,
                                                         HttpServletRequest request) {
        if (isWebsite(request)) {
            answer.header(HttpHeaders.SET_COOKIE, ResponseCookie.from(COOKIE, token).httpOnly(true).secure(true)
                    .sameSite("Strict").path("/api/v1/auth")
                    .maxAge(token.isEmpty() ? Duration.ZERO : Sessions.QUIET_LIMIT).build().toString());
        }
        return (ResponseEntity.BodyBuilder) answer;
    }

    private static String refreshToken(Refresh body, HttpServletRequest request, String cookie) {
        if (isWebsite(request)) {
            return cookie;
        }
        return body == null ? null : body.refreshToken();
    }

    private static boolean isWebsite(HttpServletRequest request) {
        return "web".equals(request.getHeader("X-Client"));
    }

    private static Source source(HttpServletRequest request, String device) {
        return new Source(request.getRemoteAddr(), device == null || device.isBlank() ? null : device);
    }
}
