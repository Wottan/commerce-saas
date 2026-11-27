package com.commercesaas.bootstrap.infrastructure;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PostgresAvailabilityTest {

    @Test
    void retriesTheDatabaseOnTheNextReadinessRequest() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject("SELECT 1", Integer.class))
                .thenReturn(1)
                .thenThrow(new CannotGetJdbcConnectionException("unavailable"))
                .thenReturn(1);
        PostgresAvailability availability = new PostgresAvailability(jdbc);

        assertTrue(availability.isAvailable());
        assertFalse(availability.isAvailable());
        assertTrue(availability.isAvailable());
    }
}
