package com.medicore.hms.identity;

import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

/**
 * The signed-in staff member, read from the verified session token.
 * The hospital (tenant) always comes from here, never from a client-supplied ID.
 */
public record CurrentUser(UUID userId, UUID hospitalId, Role role, String fullName) {

    public static CurrentUser get() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof Jwt jwt)) {
            throw new AuthenticationCredentialsNotFoundException("Not signed in");
        }
        return new CurrentUser(
                UUID.fromString(jwt.getSubject()),
                UUID.fromString(jwt.getClaimAsString(TokenService.CLAIM_HOSPITAL)),
                Role.valueOf(jwt.getClaimAsString(TokenService.CLAIM_ROLE)),
                jwt.getClaimAsString(TokenService.CLAIM_NAME));
    }
}
