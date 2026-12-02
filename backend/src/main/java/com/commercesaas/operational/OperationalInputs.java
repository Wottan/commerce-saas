package com.commercesaas.operational;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectReader;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;

import static com.commercesaas.operational.OperationalModels.*;

final class OperationalInputs {
    private static final int MAX_COMMAND_SIZE = 4096;
    private static final Pattern CURSOR_FORMAT = Pattern.compile("[A-Za-z0-9_-]{1,256}");
    private static final Set<String> ROLES = Set.of("RESPONSABLE_SUCURSAL", "OPERADOR_CAJA");
    private static final Set<String> REASONS = Set.of("CHANGE_OF_DUTIES", "ACCESS_REVIEW", "SECURITY");

    private OperationalInputs() {}

    static UUID id(String input) {
        try {
            UUID value = UUID.fromString(input);
            if (value.toString().equalsIgnoreCase(input)) {
                return value;
            }
        } catch (IllegalArgumentException ignored) {
            // Report one response for malformed path identifiers and cursor positions.
        }
        throw new OperationalErrors.InvalidRequest();
    }

    static int limit(String value) {
        if (value == null) {
            return 25;
        }
        try {
            int parsed = Integer.parseInt(value);
            if (parsed >= 1 && parsed <= 100) {
                return parsed;
            }
        } catch (NumberFormatException ignored) {
            // Invalid bounds and malformed limits share the same response.
        }
        throw new OperationalErrors.InvalidRequest();
    }

    static String assignmentCursor(ActiveAssignment assignment) {
        return encode("a:" + assignment.userId());
    }

    static UUID assignmentPosition(String cursor) {
        return cursor == null ? null : id(decode(cursor, "a:"));
    }

    static String auditCursor(AuditEvent event) {
        return encode("e:" + event.occurredAt() + "/" + event.id());
    }

    static AuditPosition auditPosition(String cursor) {
        if (cursor == null) {
            return new AuditPosition(null, null);
        }
        String[] position = decode(cursor, "e:").split("/", -1);
        if (position.length != 2) {
            throw new OperationalErrors.InvalidRequest();
        }
        try {
            OffsetDateTime time = OffsetDateTime.parse(position[0]);
            if (time.getYear() < 1 || time.getYear() > 9999 || time.getNano() % 1000 != 0
                    || !time.toString().equals(position[0])) {
                throw new OperationalErrors.InvalidRequest();
            }
            return new AuditPosition(time, id(position[1]));
        } catch (DateTimeParseException ignored) {
            throw new OperationalErrors.InvalidRequest();
        }
    }

    static String ifMatch(HttpServletRequest request) {
        var headers = request.getHeaders("If-Match");
        if (!headers.hasMoreElements()) {
            return null;
        }
        String value = headers.nextElement().strip();
        return headers.hasMoreElements() || value.length() > 256 ? "" : value;
    }

    static Command command(HttpServletRequest request, ObjectReader json) {
        try {
            String contentType = request.getContentType();
            if (contentType == null || !MediaType.APPLICATION_JSON.equalsTypeAndSubtype(MediaType.parseMediaType(contentType))) {
                return Command.INVALID;
            }
            byte[] content = request.getInputStream().readNBytes(MAX_COMMAND_SIZE + 1);
            if (content.length > MAX_COMMAND_SIZE) {
                return Command.INVALID;
            }
            JsonNode body = json.readTree(content);
            if (body == null || !body.isObject() || body.size() != 2 || !body.path("action").isTextual()) {
                return Command.INVALID;
            }
            String action = body.get("action").textValue();
            return switch (action) {
                case "ASSIGN" -> body.path("role").isTextual() && ROLES.contains(body.get("role").textValue())
                        ? new Command(action, body.get("role").textValue(), null) : Command.INVALID;
                case "REVOKE" -> body.path("reason").isTextual() && REASONS.contains(body.get("reason").textValue())
                        ? new Command(action, null, body.get("reason").textValue()) : Command.INVALID;
                default -> Command.INVALID;
            };
        } catch (IOException | IllegalArgumentException ignored) {
            return Command.INVALID;
        }
    }

    private static String decode(String cursor, String prefix) {
        if (!CURSOR_FORMAT.matcher(cursor).matches()) {
            throw new OperationalErrors.InvalidRequest();
        }
        try {
            String value = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.US_ASCII);
            if (value.startsWith(prefix) && encode(value).equals(cursor)) {
                return value.substring(prefix.length());
            }
        } catch (IllegalArgumentException ignored) {
            // Malformed base64 and invalid cursor types both return 400.
        }
        throw new OperationalErrors.InvalidRequest();
    }

    private static String encode(String value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.US_ASCII));
    }
}