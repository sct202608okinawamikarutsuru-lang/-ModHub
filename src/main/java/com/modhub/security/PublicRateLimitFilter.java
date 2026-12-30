package com.modhub.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;

/** 単一インスタンス用のIP別制限。未信頼の転送ヘッダを直接参照しない。 */
public class PublicRateLimitFilter extends OncePerRequestFilter {
    private static final int MAX_KEYS = 20_000;
    private final Map<String, Window> windows = new HashMap<>();
    private final Clock clock;
    private long lastSweep;
    private record Window(long started, long expires, int count) {}

    public PublicRateLimitFilter() { this(Clock.systemUTC()); }
    public PublicRateLimitFilter(Clock clock) { this.clock = clock; }

    synchronized boolean acquire(String key, int max, long seconds) {
        long now = clock.instant().getEpochSecond();
        if (now - lastSweep >= 60) {
            windows.values().removeIf(w -> w.expires() <= now);
            lastSweep = now;
        }
        Window w = windows.get(key);
        if (w == null || w.expires() <= now) {
            if (w == null && windows.size() >= MAX_KEYS) return false;
            windows.put(key, new Window(now, now + seconds, 1));
            return true;
        }
        if (w.count() >= max) return false;
        windows.put(key, new Window(w.started(), w.expires(), w.count() + 1));
        return true;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String path = request.getServletPath();
        if (path.isEmpty()) path = request.getRequestURI().substring(request.getContextPath().length());
        String method = request.getMethod();
        String scope = null;
        int max = 0;
        long seconds = 60;
        if ("POST".equals(method)) {
            if ("/login".equals(path)) { scope = "login"; max = 10; }
            else if ("/register".equals(path)) { scope = "register"; max = 5; seconds = 3600; }
            else if (path.matches("/mods/[^/]+/report")) { scope = "report"; max = 5; seconds = 3600; }
            else if ("/mods".equals(path) || "/upload-requests".equals(path) || path.matches("/mods/[^/]+/edit")) {
                scope = "upload"; max = 10; seconds = 3600;
            }
        } else if ("GET".equals(method) || "HEAD".equals(method)) {
            if (path.matches("/mods/[^/]+/download")) { scope = "download"; max = 20; seconds = 3600; }
        }
        if (scope != null && !acquire(scope + ":" + request.getRemoteAddr(), max, seconds)) {
            response.setStatus(429);
            response.setHeader("Retry-After", Long.toString(seconds));
            response.setContentType("text/plain;charset=UTF-8");
            response.getWriter().write("アクセスが多すぎます。時間を置いて再度お試しください。");
            return;
        }
        chain.doFilter(request, response);
    }
}
