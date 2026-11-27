package com.commercesaas.bootstrap.application;

import org.springframework.stereotype.Service;

@Service
public class Readiness {

    private final DatabaseAvailability database;

    public Readiness(DatabaseAvailability database) {
        this.database = database;
    }

    public boolean isReady() {
        return database.isAvailable();
    }
}
