package dev.junhub.base.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.context.DelegatingSecurityContextRepository;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;
import java.util.function.Supplier;

/**
 * Session-cookie auth for a single-user tool.
 *
 * CSRF (ADR-0006): the server sets a readable XSRF-TOKEN cookie; the SPA echoes it in X-XSRF-TOKEN on every
 * mutating request. Same-origin by construction (frontend and API share junhub.dev).
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final List<String> allowedOrigins;

    public SecurityConfig(@Value("${base.allowed-origins}") List<String> allowedOrigins) {
        this.allowedOrigins = allowedOrigins;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new DelegatingSecurityContextRepository(new HttpSessionSecurityContextRepository());
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, SecurityContextRepository repo) throws Exception {
        http
                .securityContext(sc -> sc.securityContextRepository(repo))
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .csrf(csrf -> csrf
                        // Only login is exempt: it has no session to protect. /me is a GET (never CSRF-checked) but is NOT
                        // exempted, so the CsrfFilter runs on it and issues the XSRF-TOKEN cookie the SPA needs before its first PUT.
                        // /auth/demo (ADR-0014) is deliberately NOT exempt either: it grants a session, so it must cost a
                        // CSRF round-trip like any other state-changing POST. A bot hitting it cold gets 403, not a session.
                        .ignoringRequestMatchers("/api/auth/login")
                        // SPA reads the XSRF-TOKEN cookie and sends it back as a header → plain handler, not Xor
                        // (XorCsrfTokenRequestAttributeHandler rejects a raw cookie value presented as a header).
                        .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                        // Spring's token is deferred: the cookie is only written when something reads it. A server-rendered page
                        // reads it in the template; an SPA never does, so we read the *request attribute* here. Reading the
                        // attribute (not the raw supplier) resolves the one token Spring already made for this request, // calling supplier.get() directly would mint a fresh token per call and the client could never match it.
                        .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler() {
                            @Override
                            public void handle(jakarta.servlet.http.HttpServletRequest request,
                                               jakarta.servlet.http.HttpServletResponse response,
                                               Supplier<CsrfToken> csrfToken) {
                                super.handle(request, response, csrfToken);
                                Object attr = request.getAttribute(CsrfToken.class.getName());
                                if (attr instanceof CsrfToken t) {
                                    t.getToken();
                                }
                            }
                        }))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/auth/login", "/api/auth/me", "/api/auth/demo").permitAll()
                        // Read is public (ADR-0012): anyone can view the roster, this is a portfolio piece and the shop
                        // week is not secret. Every write (PUT/POST/DELETE) stays manager-only.
                        .requestMatchers(HttpMethod.GET, "/api/shift/**").permitAll()
                        .requestMatchers("/api/**").hasRole("MANAGER")
                        // Everything that is not /api/** is a static asset (HTML/JS/CSS/JSON dictionaries) and carries no data;
                        // the SPA gates itself on /api/auth/me. Simpler and safer than maintaining a growing allow-list.
                        .anyRequest().permitAll())
                .exceptionHandling(ex -> ex.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)));
        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(allowedOrigins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }
}
