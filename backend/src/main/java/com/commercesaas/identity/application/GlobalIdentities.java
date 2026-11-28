package com.commercesaas.identity.application;

import java.util.Optional;
import java.util.UUID;

public interface GlobalIdentities {

    Optional<UUID> findActive(String issuer, String subject);

    boolean isActive(UUID userId);
}
