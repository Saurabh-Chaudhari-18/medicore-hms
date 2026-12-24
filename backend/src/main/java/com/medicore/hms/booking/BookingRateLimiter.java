package com.medicore.hms.booking;

import com.medicore.hms.common.ClientAddress;
import com.medicore.hms.common.TooManyRequestsException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Slows down anyone hammering the public booking page: a handful of bookings and a few dozen look-ups per hour
 * from one address, and a few look-ups per hour for one mobile number from anywhere. Kept in memory, which is
 * enough for one server; a shared store replaces it if the app ever runs on several. The table is bounded: when
 * it is full the address seen longest ago is forgotten, so a flood of new addresses cannot use up memory.
 */
@Component
public class BookingRateLimiter {

    private static final long WINDOW_MS = 60 * 60 * 1000L;
    private static final int MAX_KEYS = 20_000;

    private final Map<String, Deque<Long>> hits = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Deque<Long>> eldest) {
            return size() > MAX_KEYS;
        }
    };
    private final ClientAddress addresses;

    /** @param trustedProxies see {@link ClientAddress}: how many of our own proxies write X-Forwarded-For. */
    public BookingRateLimiter(@Value("${app.proxy.trusted-hops:1}") int trustedProxies) {
        this.addresses = new ClientAddress(trustedProxies);
    }

    /** Counts one request from the caller's address for this action. */
    public void check(HttpServletRequest request, String action, int perHour) {
        count(action + "|" + addresses.of(request), perHour);
    }

    /** Counts one request for this key (for example a mobile number), whatever address it comes from. */
    public void checkKey(String action, String key, int perHour) {
        count(action + "|" + key, perHour);
    }

    private synchronized void count(String key, int perHour) {
        long now = System.currentTimeMillis();
        Deque<Long> times = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
        while (!times.isEmpty() && times.peekFirst() < now - WINDOW_MS) {
            times.pollFirst();
        }
        if (times.size() >= perHour) {
            throw new TooManyRequestsException("Too many attempts. Please wait a while and try again, or call the hospital.");
        }
        times.addLast(now);
    }
}
