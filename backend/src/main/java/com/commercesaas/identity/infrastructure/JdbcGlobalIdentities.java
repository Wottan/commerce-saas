package com.commercesaas.identity.infrastructure;

import java.util.Optional;
import java.util.UUID;

import com.commercesaas.identity.application.GlobalIdentities;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcGlobalIdentities implements GlobalIdentities {

    private final JdbcTemplate jdbc;

    public JdbcGlobalIdentities(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<UUID> findActive(String issuer, String subject) {
        return jdbc.query("""
                SELECT eu.user_id
                FROM commerce.external_identity eu
                JOIN commerce.global_user gu ON gu.id = eu.user_id
                WHERE eu.issuer = ? AND eu.subject = ? AND gu.status = 'ACTIVE'
                """, (results, row) -> results.getObject(1, UUID.class), issuer, subject)
                .stream()
                .findFirst();
    }

    @Override
    public boolean isActive(UUID userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM commerce.global_user WHERE id = ? AND status = 'ACTIVE')
                """, Boolean.class, userId));
    }
}
