package deskpost.config;

import deskpost.service.TokenService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class TokenAuthFilter extends OncePerRequestFilter {

  public static final String HEADER = "X-Deskpost-Token";
  public static final String COOKIE = "deskpost_token";

  private final TokenService tokens;
  private final RateGate writes = new RateGate(160, 60_000);

  public TokenAuthFilter(TokenService tokens) {
    this.tokens = tokens;
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    addSecurityHeaders(response);
    String path = request.getRequestURI();
    if (path == null || !path.startsWith("/api/")) {
      chain.doFilter(request, response);
      return;
    }
    if (!authorized(request)) {
      writeJson(response, 401, "Missing or invalid local key.");
      return;
    }
    if (isWrite(request) && !path.equals("/api/feed/log") && !path.equals("/api/saved/log") && !writes.allow(System.currentTimeMillis())) {
      writeJson(response, 429, "Too many saves. Wait a minute and try again.");
      return;
    }
    chain.doFilter(request, response);
  }

  private boolean authorized(HttpServletRequest request) {
    if (tokens.matches(request.getHeader(HEADER))) {
      return true;
    }
    Cookie[] cookies = request.getCookies();
    if (cookies == null) {
      return false;
    }
    for (Cookie cookie : cookies) {
      if (COOKIE.equals(cookie.getName()) && tokens.matches(cookie.getValue())) {
        return true;
      }
    }
    return false;
  }

  private static boolean isWrite(HttpServletRequest request) {
    String method = request.getMethod();
    return "POST".equals(method) || "PUT".equals(method) || "DELETE".equals(method);
  }

  private static void addSecurityHeaders(HttpServletResponse response) {
    response.setHeader("X-Content-Type-Options", "nosniff");
    response.setHeader("X-Frame-Options", "DENY");
    response.setHeader("Referrer-Policy", "no-referrer");
    response.setHeader("Content-Security-Policy",
        "default-src 'self'; img-src 'self' data:; style-src 'self'; script-src 'self'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'");
  }

  private static void writeJson(HttpServletResponse response, int status, String message) throws IOException {
    response.setStatus(status);
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    String escaped = message.replace("\\", "\\\\").replace("\"", "\\\"");
    response.getWriter().write("{\"error\":\"" + escaped + "\"}");
  }
}
