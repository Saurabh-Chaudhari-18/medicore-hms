package com.medicore.hms.identity;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

/**
 * Refuses changes (POST, PUT, PATCH, DELETE) that a browser says were started by another website.
 * The session cookie is SameSite=Strict, but "site" is wider than our own address: a page on another
 * name under the same parent domain (for example another *.sslip.io address) counts as the same site and
 * would carry the cookie. Browsers mark every request with Sec-Fetch-Site; only our own pages say
 * "same-origin" ("none" is a typed address or bookmark). The public booking page takes no session, so
 * it is left open to links from the hospital's own website.
 */
public class SameOriginFilter extends OncePerRequestFilter {

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String site = request.getHeader("Sec-Fetch-Site");
        if (site != null && !SAFE_METHODS.contains(request.getMethod())
                && !request.getRequestURI().startsWith("/api/public/")
                && !site.equals("same-origin") && !site.equals("none")) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("application/json");
            response.getWriter().write("{\"message\":\"This request came from another website and was refused.\"}");
            return;
        }
        chain.doFilter(request, response);
    }
}
