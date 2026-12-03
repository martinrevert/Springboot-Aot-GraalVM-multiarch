package ar.com.martinrevert.movienotifier.config;

import jakarta.annotation.PostConstruct;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;

/**
 * Protects administrative dashboard, configuration, log-streaming, and full-history endpoints
 * with a constant-time shared token check when {@code app.admin.token} is configured, while
 * leaving mobile client routes ({@code /api/subscriptions/**}, {@code /api/movies/recent}) and
 * {@code /health} publicly accessible.
 */
@Component
public class AdminApiAuthFilter extends OncePerRequestFilter {

    public static final String ADMIN_TOKEN_HEADER = "X-Admin-Token";
    private static final Logger logger = LoggerFactory.getLogger(AdminApiAuthFilter.class);
    private static final String BEARER_PREFIX = "Bearer ";

    private final byte[] expectedTokenBytes;

    public AdminApiAuthFilter(@Value("${app.admin.token:}") String adminToken) {
        String trimmed = adminToken != null ? adminToken.trim() : "";
        this.expectedTokenBytes = trimmed.isEmpty() ? null : trimmed.getBytes(StandardCharsets.UTF_8);
    }

    @PostConstruct
    void logConfigurationState() {
        if (expectedTokenBytes == null) {
            logger.warn(
                "app.admin.token is not configured; administrative endpoints (/api/dashboard, /api/config/**, "
                    + "/api/logs/**, GET /api/movies) rely solely on upstream network access controls."
            );
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (expectedTokenBytes == null || HttpMethod.OPTIONS.matches(request.getMethod())) {
            return true;
        }
        return !isProtectedAdminPath(resolveApplicationPath(request));
    }

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        HttpServletResponse response,
        FilterChain filterChain
    ) throws ServletException, IOException {
        String provided = extractToken(request);
        if (provided == null || !MessageDigest.isEqual(
            expectedTokenBytes,
            provided.getBytes(StandardCharsets.UTF_8)
        )) {
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write(
                "{\"status\":401,\"error\":\"Unauthorized\","
                    + "\"message\":\"Missing or invalid admin authentication token\","
                    + "\"timestamp\":\"" + Instant.now() + "\"}"
            );
            return;
        }
        filterChain.doFilter(request, response);
    }

    static String resolveApplicationPath(HttpServletRequest request) {
        String path = request.getServletPath();
        if (path == null || path.isEmpty()) {
            String requestUri = request.getRequestURI();
            if (requestUri == null) {
                return "";
            }
            String contextPath = request.getContextPath();
            path = (contextPath != null && !contextPath.isEmpty() && requestUri.startsWith(contextPath))
                ? requestUri.substring(contextPath.length())
                : requestUri;
        }
        int semicolonIdx = path.indexOf(';');
        if (semicolonIdx >= 0) {
            path = path.substring(0, semicolonIdx);
        }
        return path;
    }

    static boolean isProtectedAdminPath(String path) {
        if (path == null || path.isEmpty()) {
            return false;
        }
        return "/api/dashboard".equals(path)
            || path.startsWith("/api/dashboard/")
            || "/api/config".equals(path)
            || path.startsWith("/api/config/")
            || "/api/logs".equals(path)
            || path.startsWith("/api/logs/")
            || "/api/movies".equals(path)
            || "/api/movies/".equals(path);
    }

    private static String extractToken(HttpServletRequest request) {
        String headerToken = request.getHeader(ADMIN_TOKEN_HEADER);
        if (headerToken != null && !headerToken.isBlank()) {
            return headerToken.trim();
        }
        String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authHeader != null && authHeader.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
            String bearer = authHeader.substring(BEARER_PREFIX.length()).trim();
            if (!bearer.isEmpty()) {
                return bearer;
            }
        }
        return null;
    }
}
