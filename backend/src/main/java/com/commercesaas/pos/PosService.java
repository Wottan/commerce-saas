package com.commercesaas.pos;

import java.time.Instant;
import java.util.Objects;
import java.util.Set;

import jakarta.servlet.http.HttpServletRequest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class PosService {
    private static final String SQL = """
            SELECT commerce.pos_command(?::uuid, ?::uuid, ?::uuid, ?, ?, ?, ?, ?::jsonb)::text
            """;
    private static final Set<String> REASONS =
            Set.of("LOST", "RETIRED", "COMPROMISED", "TRANSFER", "CREDENTIAL_REPLACEMENT", "OTHER");

    record Scope(String actor, String tenant, String store, String sessionId, Instant expiresAt) {
    }

    record Detail(byte[] body, String tag, boolean notModified) {
    }

    private final PosAttemptLimiter attempts = new PosAttemptLimiter();
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final byte[] sessionKey;
    private final byte[] tagKey;
    private final byte[] cursorKey;
    private final String keyVersion;

    PosService(JdbcTemplate jdbc, ObjectMapper json, @Value("${commerce.pos.hmac-key:}") String configuredKey) {
        this.jdbc = jdbc;
        this.json = json;
        if (configuredKey.isBlank()) {
            sessionKey = null;
            tagKey = null;
            cursorKey = null;
            keyVersion = null;
        } else {
            byte[] root;
            try {
                root = PosCrypto.decode(configuredKey, 32);
            } catch (PosProblem malformed) {
                throw new IllegalArgumentException("COMMERCE_POS_HMAC_KEY must be 32 bytes in unpadded base64url");
            }
            sessionKey = derive(root, "commerce.pos.session.v1");
            tagKey = derive(root, "commerce.pos.etag.v1");
            cursorKey = derive(root, "commerce.pos.cursor.v1");
            keyVersion = PosCrypto.sha256(sessionKey).substring(0, 16);
        }
    }

    private static byte[] derive(byte[] root, String purpose) {
        return PosCrypto.mac(root, PosCrypto.object().put("purpose", purpose));
    }

    @Transactional
    JsonNode page(Scope scope, String operation, String terminal, String limit, String after) {
        String mode = switch (operation) {
            case "LIST" -> "READ";
            case "HISTORY" -> "MANAGE";
            case "AUDIT" -> "ADMIN";
            default -> throw new IllegalArgumentException("Unsupported page type");
        };
        access(scope, mode, terminal);
        var input = target(terminal).put("limit", parseLimit(limit));
        if (after != null) {
            int split = after.indexOf('.');
            if (split != 36 || after.length() != 80) {
                throw PosProblem.invalid();
            }
            String id = PosInput.id(after.substring(0, split));
            if (!constant(cursor(scope, operation, terminal, id), after)) {
                throw PosProblem.invalid();
            }
            input.put("after", id);
        }
        var output = (ObjectNode) call(scope, operation, input);
        if (output.path("nextCursor").isTextual()) {
            output.put("nextCursor", cursor(scope, operation, terminal, output.path("nextCursor").textValue()));
        }
        return output;
    }

    private static int parseLimit(String value) {
        if (value == null) {
            return 50;
        }
        if (!value.matches("[0-9]{1,3}")) {
            throw PosProblem.invalid();
        }
        int limit = Integer.parseInt(value);
        if (limit < 1 || limit > 100) {
            throw PosProblem.invalid();
        }
        return limit;
    }

    @Transactional
    Detail detail(Scope scope, String terminal, String ifMatch, String ifNoneMatch) {
        var snapshot = readDetail(scope, terminal);
        byte[] body = PosCrypto.canonical(snapshot.required("terminal"));
        String tag = tag(scope, snapshot, body);
        return new Detail(body, tag, PosInput.notModified(ifMatch, ifNoneMatch, tag));
    }

    @Transactional
    JsonNode issue(Scope scope, HttpServletRequest request, String ifMatch) {
        access(scope, "READ", null);
        var body = PosInput.body(request);
        String purpose = PosInput.required(body, "purpose");
        var input = PosCrypto.object().put("purpose", purpose).put("nonce", PosCrypto.nonce());
        switch (purpose) {
            case "ENROLL" -> issueEnroll(scope, body, input);
            case "CHECK" -> {
                PosInput.fields(body, "purpose", "terminalId");
                input.put("terminalId", PosInput.id(body, "terminalId"));
            }
            case "AUTHORIZE", "ROTATE" -> {
                String terminal = PosInput.id(body, "terminalId");
                var snapshot = readDetail(scope, terminal);
                PosInput.editTag(ifMatch, tag(scope, snapshot, PosCrypto.canonical(snapshot.required("terminal"))));
                input.put("terminalId", terminal);
                if ("AUTHORIZE".equals(purpose)) {
                    PosInput.fields(body, "purpose", "terminalId", "cashRegisterId");
                    input.put("cashRegisterId", PosInput.id(body, "cashRegisterId"));
                } else {
                    PosInput.fields(body, "purpose", "terminalId", "candidatePublicKey");
                    input.put("candidatePublicKey", key(body, "candidatePublicKey"));
                }
            }
            default -> throw PosProblem.invalid();
        }
        attempts.attempt(scope.actor(), sessionBinding(scope));
        JsonNode context = call(scope, "ISSUE", input).required("context");
        var response = PosCrypto.object();
        response.set("challengeId", context.required("challengeId"));
        response.set("expiresAt", context.required("expiresAt"));
        response.put("signingInput", PosCrypto.encode(PosCrypto.signingBytes(context)));
        if (!context.path("intentId").isNull() && context.has("intentId")) {
            response.set("intentId", context.required("intentId"));
        }
        return response;
    }

    private void issueEnroll(Scope scope, ObjectNode body, ObjectNode input) {
        access(scope, "MANAGE", null);
        if (body.has("intentId")) {
            PosInput.fields(body, "purpose", "intentId");
            input.put("intentId", PosInput.id(body, "intentId"));
        } else {
            PosInput.fields(body, "purpose", "installationId", "name", "publicKey");
            input.put("installationId", PosInput.installation(body));
            input.put("name", PosInput.name(body));
            input.put("publicKey", key(body, "publicKey"));
        }
    }

    private static String key(JsonNode body, String field) {
        String encoded = PosInput.required(body, field);
        PosCrypto.publicKey(encoded);
        return encoded;
    }

    @Transactional
    JsonNode enroll(Scope scope, HttpServletRequest request) {
        access(scope, "MANAGE", null);
        var body = PosInput.body(request);
        PosInput.fields(body, "intentId", "proof");
        var input = PosCrypto.object().put("action", "ENROLL").put("intentId", PosInput.id(body, "intentId"));
        return applyProof(scope, input, body.required("proof"), null);
    }

    @Transactional
    void change(Scope scope, String terminal, HttpServletRequest request, String ifMatch) {
        access(scope, "MANAGE", terminal);
        var body = PosInput.body(request);
        String discriminator = body.path("action").asText();
        if ("OFFLINE_GRANT".equals(discriminator) || "OFFLINE_WITHDRAW".equals(discriminator)) {
            access(scope, "ADMIN", null);
            PosInput.fields(body, "action");
            var input = target(terminal).put("action", discriminator);
            var prepared = call(scope, "PREPARE", input);
            PosInput.editTag(ifMatch, tag(scope, prepared, PosCrypto.canonical(prepared.required("terminal"))));
            call(scope, "APPLY", input);
            return;
        }
        var snapshot = readDetail(scope, terminal);
        PosInput.editTag(ifMatch, tag(scope, snapshot, PosCrypto.canonical(snapshot.required("terminal"))));
        String action = PosInput.required(body, "action");
        var input = target(terminal).put("action", action);
        switch (action) {
            case "LINK" -> {
                PosInput.fields(body, "action", "cashRegisterId");
                input.put("cashRegisterId", PosInput.id(body, "cashRegisterId"));
                call(scope, "APPLY", input);
            }
            case "AUTHORIZE" -> {
                PosInput.fields(body, "action", "cashRegisterId", "proof");
                input.put("cashRegisterId", PosInput.id(body, "cashRegisterId"));
                applyProof(scope, input, body.required("proof"), null);
            }
            case "ROTATE" -> {
                PosInput.fields(body, "action", "proof", "candidateSignature");
                applyProof(scope, input, body.required("proof"),
                        PosCrypto.decode(PosInput.required(body, "candidateSignature"), 64));
            }
            case "REVOKE" -> {
                PosInput.fields(body, "action", "reason");
                String reason = PosInput.required(body, "reason");
                if (!REASONS.contains(reason)) {
                    throw PosProblem.invalid();
                }
                input.put("reason", reason);
                call(scope, "APPLY", input);
            }
            default -> throw PosProblem.invalid();
        }
    }

    @Transactional
    void check(Scope scope, String terminal, HttpServletRequest request) {
        access(scope, "CHECK", terminal);
        applyProof(scope, target(terminal).put("action", "CHECK"), PosInput.body(request), null);
    }

    private JsonNode applyProof(Scope scope, ObjectNode input, JsonNode proof, byte[] candidateSignature) {
        PosInput.fields(proof, "challengeId", "signature");
        input.put("challengeId", PosInput.id(proof, "challengeId"));
        byte[] signature = PosCrypto.decode(PosInput.required(proof, "signature"), 64);
        attempts.attempt(scope.actor(), sessionBinding(scope));
        JsonNode prepared = call(scope, "PREPARE", input);
        byte[] message = PosCrypto.signingBytes(prepared.required("context"));
        if (!PosCrypto.verify(prepared.required("publicKey").textValue(), message, signature)
                || candidateSignature != null && !PosCrypto.verify(
                        prepared.required("candidatePublicKey").textValue(), message, candidateSignature)) {
            if ("CHECK".equals(input.path("action").textValue())) {
                throw new PosProblem(404, "NOT_FOUND");
            }
            throw new PosProblem(409, "POS_PROOF_INVALID");
        }
        return call(scope, "APPLY", input);
    }

    private JsonNode readDetail(Scope scope, String terminal) {
        return call(scope, "DETAIL", target(terminal));
    }

    private void access(Scope scope, String mode, String terminal) {
        call(scope, "ACCESS", target(terminal).put("mode", mode));
    }

    private JsonNode call(Scope scope, String operation, ObjectNode input) {
        String result = jdbc.queryForObject(SQL, String.class, scope.actor(), scope.tenant(), scope.store(),
                scope.sessionId(), scope.expiresAt().toEpochMilli(), sessionBinding(scope), operation, input.toString());
        try {
            return json.readTree(Objects.requireNonNull(result));
        } catch (JsonProcessingException malformed) {
            throw new IllegalStateException("Invalid POS database result", malformed);
        }
    }

    private String sessionBinding(Scope scope) {
        if (sessionKey == null) {
            throw new PosProblem(503, "SERVICE_UNAVAILABLE");
        }
        var context = PosCrypto.object().put("domain", "commerce.pos.session.v1")
                .put("sessionId", scope.sessionId()).put("actor", scope.actor()).put("keyVersion", keyVersion);
        return keyVersion + "." + PosCrypto.encode(PosCrypto.mac(sessionKey, context));
    }

    private String tag(Scope scope, JsonNode snapshot, byte[] body) {
        var context = PosCrypto.object().put("domain", "commerce.pos.etag.v1")
                .put("bodySha256", PosCrypto.sha256(body)).put("actor", scope.actor())
                .put("tenant", scope.tenant()).put("store", scope.store())
                .put("sessionBinding", sessionBinding(scope));
        for (String field : Set.of("authorization", "lifecycleGeneration", "terminalRevision")) {
            context.set(field, snapshot.required(field));
        }
        return "\"pos1." + PosCrypto.encode(PosCrypto.mac(tagKey, context)) + "\"";
    }

    private String cursor(Scope scope, String operation, String terminal, String id) {
        var context = PosCrypto.object().put("domain", "commerce.pos.cursor.v1").put("operation", operation)
                .put("actor", scope.actor()).put("tenant", scope.tenant()).put("store", scope.store())
                .put("terminal", terminal).put("id", id);
        return id + "." + PosCrypto.encode(PosCrypto.mac(cursorKey, context));
    }

    private static ObjectNode target(String terminal) {
        var input = PosCrypto.object();
        if (terminal != null) {
            input.put("terminalId", terminal);
        }
        return input;
    }

    private static boolean constant(String left, String right) {
        return java.security.MessageDigest.isEqual(left.getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                right.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
    }
}
