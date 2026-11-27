package com.security.graphqlinjection.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * RANJIVO: Naivni rate limiting.
 *
 * Limit se broji po HTTP zahtevu (jedan POST na /graphql = jedan "pokusaj"),
 * a ne po GraphQL operaciji. Posto GraphQL dozvoljava da se u jednom zahtevu
 * posalje proizvoljan broj aliasiranih operacija (npr. vise 'login' poziva pod
 * razlicitim aliasima) ili batch niz operacija, napadac moze da izvede
 * neograniceno mnogo logickih pokusaja trosevci samo jedan "token" iz limita.
 *
 * Time se rate limiting kao zastita od brute-force napada efektivno zaobilazi.
 */
@Component
@Order(1)
public class RateLimitFilter extends OncePerRequestFilter {

    // Maksimalan broj HTTP zahteva po IP adresi unutar prozora.
    // Namerno dovoljno visok da normalno koriscenje UI-ja prolazi; obara ga
    // tek brute-force skripta sa mnogo UZASTOPNIH zahteva. Jedan zahtev sa vise
    // aliasiranih/batch operacija se racuna kao 1 i tako ZAOBILAZI limit.
    private static final int MAX_REQUESTS = 60;
    // Trajanje prozora u milisekundama
    private static final long WINDOW_MS = 60_000;

    private final Map<String, Window> buckets = new ConcurrentHashMap<>();

    private static class Window {
        volatile long windowStart;
        final AtomicInteger count = new AtomicInteger(0);

        Window(long start) {
            this.windowStart = start;
        }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain)
            throws ServletException, IOException {

        // Rate limit se primenjuje samo na GraphQL endpoint
        if (!request.getRequestURI().startsWith("/graphql")) {
            filterChain.doFilter(request, response);
            return;
        }

        String ip = request.getRemoteAddr();
        long now = System.currentTimeMillis();

        Window window = buckets.computeIfAbsent(ip, k -> new Window(now));

        // Reset prozora ako je istekao
        if (now - window.windowStart > WINDOW_MS) {
            window.windowStart = now;
            window.count.set(0);
        }

        int current = window.count.incrementAndGet();

        if (current > MAX_REQUESTS) {
            response.setStatus(429);
            response.setContentType("application/json");
            response.getWriter().write(
                    "{\"errors\":[{\"message\":\"Too many requests. Try again later.\"}]}");
            return;
        }

        filterChain.doFilter(request, response);
    }
}
