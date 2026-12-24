package com.medicore.hms.identity;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

/**
 * After the admin resets a password, the staff member can only see who they are, change the password and sign
 * out until they have chosen their own. So a password the admin knows cannot be used to work as that person.
 */
public class PasswordChangeFilter extends OncePerRequestFilter {

    public static final String AUTHORITY = "PASSWORD_CHANGE_REQUIRED";
    private static final Set<String> ALLOWED = Set.of("/api/auth/me", "/api/auth/password", "/api/auth/logout");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getAuthorities().stream().anyMatch(a -> AUTHORITY.equals(a.getAuthority()))
                && !ALLOWED.contains(request.getRequestURI())) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("application/json");
            response.getWriter().write("{\"code\":\"PASSWORD_CHANGE_REQUIRED\",\"message\":"
                    + "\"Your password was reset by the admin. Choose your own password on the My account page first.\"}");
            return;
        }
        chain.doFilter(request, response);
    }
}
