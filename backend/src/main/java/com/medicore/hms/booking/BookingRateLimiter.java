package com.medicore.hms.booking;

import com.medicore.hms.common.TooManyRequestsException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Slows down anyone hammering the public booking page from one address: a handful of bookings
 * and a few dozen look-ups per hour. Kept in memory, which is enough for one server; a shared
 * store replaces it if the app ever runs on several.
 */
@Component
public class BookingRateLimiter {

    private static final long WINDOW_MS = 60 * 60 * 1000L;
    private static final int MAX_KEYS = 20_000;

    private final Map<String, Deque<Long>> hits = new ConcurrentHashMap<>();
    private final int trustedProxies;

    /**
     * @param trustedProxies how many of our own proxies write the caller's address into
     *                       X-Forwarded-For. Usually 1: the web app fills it in when it is missing, and on a
     *                       server Caddy replaces whatever the caller sent with the real address; the web app
     *                       then passes that on unchanged. 0 ignores the header altogether.
     */
    public BookingRateLimiter(@Value("${app.proxy.trusted-hops:1}") int trustedProxies) {
        this.trustedProxies = Math.max(0, trustedProxies);
    }

    public void check(HttpServletRequest request, String action, int perHour) {
        String key = action + "|" + clientAddress(request, trustedProxies);
        long now = System.currentTimeMillis();
        if (hits.size() > MAX_KEYS) {
            hits.entrySet().removeIf(e -> e.getValue().isEmpty() || e.getValue().peekLast() < now - WINDOW_MS);
        }
        Deque<Long> times = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && times.peekFirst() < now - WINDOW_MS) {
                times.pollFirst();
            }
            if (times.size() >= perHour) {
                throw new TooManyRequestsException("Too many attempts. Please wait a while and try again, or call the hospital.");
            }
            times.addLast(now);
        }
    }

    /**
     * Proxies that append to X-Forwarded-For add the address they received the request from at the
     * end. With n trusted ones, the caller is the n-th entry from the end; anything before that was
     * sent by the caller and cannot be trusted.
     */
    static String clientAddress(HttpServletRequest request, int trustedProxies) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (trustedProxies == 0 || forwarded == null || forwarded.isBlank()) {
            return request.getRemoteAddr();
        }
        String[] parts = forwarded.split(",");
        int index = Math.max(0, parts.length - trustedProxies);
        return parts[index].trim();
    }
}
