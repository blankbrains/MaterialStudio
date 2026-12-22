package com.materialstudio.auth;

import com.materialstudio.auth.dto.LoginRequest;
import com.materialstudio.auth.dto.LoginResponse;
import com.materialstudio.auth.dto.MeResponse;
import com.materialstudio.auth.dto.RegisterRequest;
import com.materialstudio.auth.dto.UserView;
import com.materialstudio.common.AuthPrincipal;
import com.materialstudio.config.AppProperties;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService authService;
    private final JwtTokenProvider tokens;
    private final AppProperties props;

    public AuthController(AuthService authService, JwtTokenProvider tokens, AppProperties props) {
        this.authService = authService;
        this.tokens = tokens;
        this.props = props;
    }

    @PostMapping("/register")
    public ResponseEntity<UserView> register(@Valid @RequestBody RegisterRequest req) {
        return ResponseEntity.status(201).body(authService.register(req));
    }

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest req) {
        LoginResponse resp = authService.login(req);
        ResponseCookie cookie = ResponseCookie.from(props.jwt().cookieName(), resp.token())
                .httpOnly(true)
                .secure(props.jwt().cookieSecure())
                .sameSite("Lax")
                .path("/")
                .maxAge(Duration.ofSeconds(tokens.ttlSeconds()))
                .build();
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie.toString()).body(resp);
    }

    @GetMapping("/me")
    public MeResponse me(@AuthenticationPrincipal AuthPrincipal principal) {
        if (principal == null) return new MeResponse(false, null);
        UserView view = authService.findView(principal.userId());
        return new MeResponse(view != null, view);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout() {
        ResponseCookie cookie = ResponseCookie.from(props.jwt().cookieName(), "")
                .httpOnly(true).secure(props.jwt().cookieSecure()).sameSite("Lax").path("/")
                .maxAge(Duration.ZERO).build();
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie.toString()).build();
    }
}
