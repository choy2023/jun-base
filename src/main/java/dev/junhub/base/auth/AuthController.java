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
 * A successful login stores an Authentication in the HTTP session, the browser only ever holds a HttpOnly cookie.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    public static final String AUTH_ATTR = "SPRING_SECURITY_CONTEXT";
    private static final String PRINCIPAL = "manager";

    /** Session attribute marking a demo sign-in (ADR-0014), so later rules can treat it differently. */
    public static final String DEMO_ATTR = "junbase.demo";

    private final PasswordEncoder passwordEncoder;
    private final String passwordHash;
    private final int sessionHours;
    private final boolean demoLogin;

    public AuthController(PasswordEncoder passwordEncoder,
                          @Value("${base.password-hash}") String passwordHash,
                          @Value("${base.session-hours:720}") int sessionHours,
                          @Value("${base.demo-login:false}") boolean demoLogin) {
        this.passwordEncoder = passwordEncoder;
        this.passwordHash = passwordHash;
        this.sessionHours = sessionHours;
        this.demoLogin = demoLogin;
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody Map<String, String> body, HttpServletRequest request) {
        String password = body.getOrDefault("password", "");
        if (password.isEmpty() || !passwordEncoder.matches(password, passwordHash)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "invalid_password"));
        }
        return ResponseEntity.ok(establish(request, false));
    }

    /**
     * One-click demo sign-in (ADR-0014). Off unless {@code base.demo-login=true}; when off the route does not
     * exist (404, not 403, so its presence is not advertised). Still behind CSRF like every POST: the caller
     * must have an XSRF cookie, which the SPA fetches via /me. The session is the real manager session, marked
     * {@link #DEMO_ATTR} so a later "demo can only read" rule has a hook.
     */
    @PostMapping("/demo")
    public ResponseEntity<?> demo(HttpServletRequest request) {
        if (!demoLogin) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(establish(request, true));
    }

    private Map<String, Object> establish(HttpServletRequest request, boolean demo) {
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
        if (demo) {
            session.setAttribute(DEMO_ATTR, Boolean.TRUE);
        }
        session.setMaxInactiveInterval(sessionHours * 3600);
        SecurityContextHolder.setContext(context);
        return Map.of("ok", true, "expiresInHours", sessionHours, "demo", demo);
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
    public ResponseEntity<?> me(Authentication authentication, HttpServletRequest request) {
        boolean in = authentication != null && authentication.isAuthenticated()
                && !"anonymousUser".equals(authentication.getName());
        HttpSession session = request.getSession(false);
        boolean demo = in && session != null && Boolean.TRUE.equals(session.getAttribute(DEMO_ATTR));
        // demoLogin tells the SPA whether to offer the one-click button at all; demo tells it this session came from there.
        return ResponseEntity.ok(Map.of("authenticated", in, "demoLogin", demoLogin, "demo", demo));
    }
}
