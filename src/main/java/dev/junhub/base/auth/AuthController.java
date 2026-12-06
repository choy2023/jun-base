package dev.junhub.base.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Single-password login (ADR-001).
 * There is exactly one principal ("manager") and one secret; the bcrypt hash lives in an env var, not the DB.
 * A successful login stores an Authentication in the HTTP session — the browser only ever holds a HttpOnly cookie.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    public static final String AUTH_ATTR = "SPRING_SECURITY_CONTEXT";
    private static final String PRINCIPAL = "manager";

    private final PasswordEncoder passwordEncoder;
    private final String passwordHash;
    private final int sessionHours;

    public AuthController(PasswordEncoder passwordEncoder,
                          @Value("${base.password-hash}") String passwordHash,
                          @Value("${base.session-hours:720}") int sessionHours) {
        this.passwordEncoder = passwordEncoder;
        this.passwordHash = passwordHash;
        this.sessionHours = sessionHours;
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody Map<String, String> body, HttpServletRequest request) {
        String password = body.getOrDefault("password", "");
        if (password.isEmpty() || !passwordEncoder.matches(password, passwordHash)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "invalid_password"));
        }

        Authentication auth = new UsernamePasswordAuthenticationToken(
                PRINCIPAL, null, List.of(new SimpleGrantedAuthority("ROLE_MANAGER")));
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);

        // Rotate the session id on privilege change (session-fixation defence), then persist the context.
        HttpSession old = request.getSession(false);
        if (old != null) {
            old.invalidate();
        }
        HttpSession session = request.getSession(true);
        session.setAttribute(AUTH_ATTR, context);
        session.setMaxInactiveInterval(sessionHours * 3600);
        SecurityContextHolder.setContext(context);
        return ResponseEntity.ok(Map.of("ok", true, "expiresInHours", sessionHours));
    }

    @PostMapping("/logout")
    public ResponseEntity<?> logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        return ResponseEntity.ok(Map.of("ok", true));
    }

    @GetMapping("/me")
    public ResponseEntity<?> me(Authentication authentication) {
        boolean in = authentication != null && authentication.isAuthenticated()
                && !"anonymousUser".equals(authentication.getName());
        return ResponseEntity.ok(Map.of("authenticated", in));
    }
}
