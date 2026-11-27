package com.commercesaas.bootstrap.infrastructure;

import com.commercesaas.bootstrap.application.DatabaseAvailability;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class PostgresAvailability implements DatabaseAvailability {

    private final JdbcTemplate jdbc;

    PostgresAvailability(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean isAvailable() {
        try {
            return Integer.valueOf(1).equals(jdbc.queryForObject("SELECT 1", Integer.class));
        } catch (DataAccessException unavailable) {
            return false;
        }
    }
}
