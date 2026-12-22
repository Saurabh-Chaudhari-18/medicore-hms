package com.medicore.hms.common;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Hospital-scoped running numbers and short locks, done in the database so they stay correct
 * when two people act at the same moment.
 */
@Service
public class CounterService {

    private final JdbcTemplate jdbc;

    public CounterService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Returns the next number for this key (1, 2, 3, ...). Never returns the same number twice. */
    @Transactional(propagation = Propagation.MANDATORY)
    public long next(UUID hospitalId, String key) {
        Long value = jdbc.queryForObject(
                "INSERT INTO hospital_counters (hospital_id, counter_key, value) VALUES (?, ?, 1) "
                        + "ON CONFLICT (hospital_id, counter_key) "
                        + "DO UPDATE SET value = hospital_counters.value + 1 RETURNING value",
                Long.class, hospitalId, key);
        if (value == null) {
            throw new IllegalStateException("Counter did not return a value");
        }
        return value;
    }

    /** Holds a lock on this key until the current transaction ends; others with the same key wait. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(String key) {
        jdbc.queryForList("SELECT pg_advisory_xact_lock(hashtext(?))", key);
    }
}
