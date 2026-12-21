package com.medicore.hms.identity;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record SecurityProperties(Jwt jwt, Cookie cookie) {

    public record Jwt(String secret, int ttlHours) {
    }

    public record Cookie(String name, boolean secure) {
    }
}
