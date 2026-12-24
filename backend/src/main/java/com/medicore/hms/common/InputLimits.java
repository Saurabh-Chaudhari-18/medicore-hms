package com.medicore.hms.common;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.datatype.jsr310.deser.InstantDeserializer;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateDeserializer;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateTimeDeserializer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * Limits on what a request may contain, so that one request cannot use up the server's memory or put
 * impossible values into the records: a body of at most 1 MB, text values of at most 200,000 characters,
 * and dates between the years 1900 and 2200.
 */
@Configuration
public class InputLimits {

    public static final long MAX_BODY_BYTES = 1024 * 1024;
    static final int MIN_YEAR = 1900;
    static final int MAX_YEAR = 2200;

    @Bean
    Jackson2ObjectMapperBuilderCustomizer inputLimitsForJson() {
        SimpleModule dates = new SimpleModule("medicore-date-range");
        dates.addDeserializer(LocalDate.class, new Ranged<>(LocalDateDeserializer.INSTANCE) {
            @Override int year(LocalDate v) { return v.getYear(); }
        });
        dates.addDeserializer(LocalDateTime.class, new Ranged<>(LocalDateTimeDeserializer.INSTANCE) {
            @Override int year(LocalDateTime v) { return v.getYear(); }
        });
        dates.addDeserializer(Instant.class, new Ranged<>(InstantDeserializer.INSTANT) {
            @Override int year(Instant v) {
                long seconds = v.getEpochSecond();
                // Outside LocalDateTime's range: certainly outside ours.
                if (seconds < -62_000_000_000L || seconds > 7_000_000_000L) return seconds < 0 ? Integer.MIN_VALUE : Integer.MAX_VALUE;
                return v.atOffset(ZoneOffset.UTC).getYear();
            }
        });
        return builder -> builder.postConfigurer(mapper -> {
            // Registered last, so these date readers take the place of the standard ones.
            mapper.registerModule(dates);
            mapper.getFactory().setStreamReadConstraints(StreamReadConstraints.builder()
                    .maxStringLength(200_000).maxDocumentLength(MAX_BODY_BYTES).build());
        });
    }

    /** A date read with Jackson's own reader, then refused if its year is out of range. */
    abstract static class Ranged<T> extends JsonDeserializer<T> {
        private final JsonDeserializer<T> inner;

        Ranged(JsonDeserializer<T> inner) {
            this.inner = inner;
        }

        abstract int year(T value);

        @Override
        public T deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            T value = inner.deserialize(p, ctxt);
            if (value != null) {
                int y = year(value);
                if (y < MIN_YEAR || y > MAX_YEAR) {
                    return ctxt.reportInputMismatch(this, "Date out of range: " + value);
                }
            }
            return value;
        }
    }

    /** Refuses bodies over 1 MB before they are read, whether or not they say their size up front. */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    OncePerRequestFilter bodySizeLimit() {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                    throws ServletException, IOException {
                long length = request.getContentLengthLong();
                if (length > MAX_BODY_BYTES) {
                    response.setStatus(413);
                    response.setContentType("application/json");
                    response.getWriter().write("{\"message\":\"The request is too large.\"}");
                    return;
                }
                chain.doFilter(request, response);
            }
        };
    }
}
