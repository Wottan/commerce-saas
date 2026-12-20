package com.commercesaas.pos;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

final class PosAttemptLimiter {
    private static final int ACTOR_LIMIT = 120;
    private static final int SESSION_LIMIT = 60;
    private static final int MAX_TRACKED = 10_000;

    private final Map<String, Integer> actors = new HashMap<>();
    private final Map<String, Integer> sessions = new HashMap<>();
    private long window;

    synchronized void attempt(String actor, String binding) {
        long minute = Instant.now().getEpochSecond() / 60;
        if (minute != window) {
            actors.clear();
            sessions.clear();
            window = minute;
        }
        if (actors.getOrDefault(actor, 0) >= ACTOR_LIMIT || sessions.getOrDefault(binding, 0) >= SESSION_LIMIT
                || sessions.size() >= MAX_TRACKED && !sessions.containsKey(binding)) {
            throw new PosProblem(429, "RATE_LIMITED");
        }
        actors.merge(actor, 1, Integer::sum);
        sessions.merge(binding, 1, Integer::sum);
    }
}
