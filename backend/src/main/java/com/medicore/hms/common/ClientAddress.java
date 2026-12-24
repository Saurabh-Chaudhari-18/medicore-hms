package com.medicore.hms.common;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * The caller's address, for slowing down abuse. X-Forwarded-For is only believed for the number of our own
 * proxies that write it (TRUSTED_PROXY_HOPS): on a server that is Caddy, which replaces whatever the caller sent.
 * The web app passes the header on unchanged and adds nothing, so where nothing in front of it rewrites the header,
 * set TRUSTED_PROXY_HOPS=0. IPv6 addresses are grouped by their /64 network, since one home or phone gets a
 * whole /64 and could otherwise use a fresh address for every request.
 */
@Component
public class ClientAddress {

    private static final Pattern IPV6 = Pattern.compile("[0-9a-fA-F:]{2,39}");

    private final int trustedProxies;

    public ClientAddress(@Value("${app.proxy.trusted-hops:1}") int trustedProxies) {
        this.trustedProxies = Math.max(0, trustedProxies);
    }

    public String of(HttpServletRequest request) {
        return group(raw(request, trustedProxies));
    }

    static String raw(HttpServletRequest request, int trustedProxies) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (trustedProxies == 0 || forwarded == null || forwarded.isBlank()) {
            return request.getRemoteAddr();
        }
        String[] parts = forwarded.split(",");
        int index = Math.max(0, parts.length - trustedProxies);
        String value = parts[index].trim();
        return value.length() > 64 ? value.substring(0, 64) : value;
    }

    /** IPv6 to its /64 network ("2001:db8:1:2::/64"); anything else unchanged. Never looks anything up. */
    static String group(String address) {
        if (address == null || !address.contains(":") || !IPV6.matcher(address).matches()) {
            return address;
        }
        String[] halves = address.split("::", -1);
        if (halves.length > 2) {
            return address;
        }
        String[] head = halves[0].isEmpty() ? new String[0] : halves[0].split(":");
        String[] tail = halves.length == 2 && !halves[1].isEmpty() ? halves[1].split(":") : new String[0];
        String[] groups = new String[8];
        java.util.Arrays.fill(groups, "0");
        if (halves.length == 1 && head.length != 8) {
            return address;
        }
        for (int i = 0; i < head.length && i < 8; i++) groups[i] = head[i];
        for (int i = 0; i < tail.length && i < 8; i++) groups[8 - tail.length + i] = tail[i];
        StringBuilder out = new StringBuilder();
        try {
            for (int i = 0; i < 4; i++) {
                if (groups[i].length() > 4) return address;
                out.append(Integer.toHexString(Integer.parseInt(groups[i].isEmpty() ? "0" : groups[i], 16))).append(':');
            }
        } catch (NumberFormatException e) {
            return address;
        }
        return out.append(":/64").toString();
    }
}
