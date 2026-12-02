package com.commercesaas.cashregister;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectReader;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;

final class CashRegisterInputs {
    private static final Pattern MARKER = Pattern.compile("[A-Za-z0-9_-]{1,192}");
    private static final Pattern CODE = Pattern.compile(" *[A-Za-z0-9][A-Za-z0-9_-]{0,31} *");
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cc}\\p{Cs}]");
    private static final Set<String> REASONS = Set.of("REPLACEMENT", "STORE_REORGANIZATION", "OTHER");
    private static final DateTimeFormatter UTC_MICROSECONDS =
            DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSSSS'Z'").withZone(ZoneOffset.UTC);

    private CashRegisterInputs() {}

    record Input(String operation, String value, String error) {
        static final Input INVALID = new Input(null, null, "INVALID");
        static final Input UNSUPPORTED = new Input(null, null, "UNSUPPORTED");
    }

    record AuditPosition(OffsetDateTime time, UUID id) {}
    static final class InvalidRequest extends RuntimeException {}

    static UUID id(String value) {
        try {
            UUID parsed = UUID.fromString(value);
            if (parsed.toString().equalsIgnoreCase(value)) {
                return parsed;
            }
        } catch (IllegalArgumentException ignored) {
            // Use the same response for malformed route identifiers and cursors.
        }
        throw new InvalidRequest();
    }

    static int limit(String value) {
        if (value == null) {
            return 50;
        }
        if (value.matches("[0-9]{1,3}")) {
            int limit = Integer.parseInt(value);
            if (limit >= 1 && limit <= 100) {
                return limit;
            }
        }
        throw new InvalidRequest();
    }

    static String encode(String position) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(position.getBytes(StandardCharsets.US_ASCII));
    }

    static UUID registerPosition(String cursor) {
        return cursor == null ? null : id(decode(cursor, "cr1:"));
    }

    static Long historyPosition(String cursor) {
        if (cursor == null) {
            return null;
        }
        String value = decode(cursor, "ch1:");
        try {
            long revision = Long.parseLong(value);
            if (revision > 0 && Long.toString(revision).equals(value)) {
                return revision;
            }
        } catch (NumberFormatException ignored) {
            // Treat overflow like any invalid cursor.
        }
        throw new InvalidRequest();
    }

    static AuditPosition auditPosition(String cursor) {
        if (cursor == null) {
            return new AuditPosition(null, null);
        }
        String[] position = decode(cursor, "ca1:").split("/", -1);
        if (position.length == 2) {
            try {
                OffsetDateTime time = OffsetDateTime.parse(position[0]);
                if (time.getYear() >= 1 && time.getYear() <= 9999 && UTC_MICROSECONDS.format(time).equals(position[0])) {
                    return new AuditPosition(time, id(position[1]));
                }
            } catch (java.time.DateTimeException ignored) {
                // Treat invalid dates like any invalid cursor.
            }
        }
        throw new InvalidRequest();
    }

    static String auditCursor(OffsetDateTime time, UUID id) {
        return encode("ca1:" + UTC_MICROSECONDS.format(time) + "/" + id);
    }

    private static String decode(String cursor, String prefix) {
        if (MARKER.matcher(cursor).matches()) {
            try {
                String decoded = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.US_ASCII);
                if (decoded.startsWith(prefix) && encode(decoded).equals(cursor)) {
                    return decoded.substring(prefix.length());
                }
            } catch (IllegalArgumentException ignored) {
                // Bad encoding and a cursor from another operation share one response.
            }
        }
        throw new InvalidRequest();
    }

    static String ifMatch(HttpServletRequest request) {
        var values = request.getHeaders("If-Match");
        if (!values.hasMoreElements()) {
            return null;
        }
        String value = values.nextElement().strip();
        return values.hasMoreElements() || value.length() > 256 || !value.matches("\"[!#-~]*\"") ? "" : value;
    }

    static Input command(HttpServletRequest request, ObjectReader json, boolean create) {
        try {
            String contentType = request.getContentType();
            if (contentType == null) {
                return Input.UNSUPPORTED;
            }
            MediaType type = MediaType.parseMediaType(contentType);
            if (!MediaType.APPLICATION_JSON.equalsTypeAndSubtype(type)
                    || type.getCharset() != null && !StandardCharsets.UTF_8.equals(type.getCharset())) {
                return Input.UNSUPPORTED;
            }
            byte[] content = request.getInputStream().readNBytes(4097);
            if (content.length > 4096) {
                return Input.INVALID;
            }
            String decoded = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content)).toString();
            JsonNode body = json.readTree(decoded);
            if (body == null || !body.isObject() || body.size() != 2) {
                return Input.INVALID;
            }
            String name = text(body, "name");
            if (create) {
                String code = text(body, "code");
                return code != null && code.length() <= 128 && CODE.matcher(code).matches() && validName(name)
                        ? new Input(code, name, null) : Input.INVALID;
            }
            String action = text(body, "action");
            if ("RENAME".equals(action) && validName(name)) {
                return new Input(action, name, null);
            }
            String reason = text(body, "reason");
            return "RETIRE".equals(action) && reason != null && REASONS.contains(reason)
                    ? new Input(action, reason, null) : Input.INVALID;
        } catch (IOException | IllegalArgumentException ignored) {
            return Input.INVALID;
        }
    }

    private static String text(JsonNode body, String key) {
        return body.path(key).textValue();
    }

    private static boolean validName(String value) {
        if (value == null || value.codePointCount(0, value.length()) > 256 || CONTROL.matcher(value).find()) {
            return false;
        }
        String trimmed = value.trim(); // C0 characters were already rejected, leaving only U+0020.
        return !trimmed.isEmpty() && trimmed.codePointCount(0, trimmed.length()) <= 120;
    }
}
