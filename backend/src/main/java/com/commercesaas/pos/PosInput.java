package com.commercesaas.pos;

import java.io.IOException;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;

final class PosInput {
    private static final int MAX_BODY = 8192;
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private static final Pattern UUID_FORMAT =
            Pattern.compile("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}");
    private static final Pattern EDIT_TAG = Pattern.compile("\"pos1\\.[A-Za-z0-9_-]{43}\"");
    private static final Pattern ENTITY_TAG = Pattern.compile("(?:W/)?\"[\\x21\\x23-\\x7e\\x80-\\xff]*\"");

    private PosInput() {
    }

    static ObjectNode body(HttpServletRequest request) {
        try {
            String type = request.getContentType();
            if (type == null || !MediaType.APPLICATION_JSON.isCompatibleWith(MediaType.parseMediaType(type))) {
                throw unsupported();
            }
            byte[] bytes = request.getInputStream().readNBytes(MAX_BODY + 1);
            if (bytes.length > MAX_BODY) {
                throw PosProblem.invalid();
            }
            JsonNode body = JSON.readTree(bytes);
            if (!(body instanceof ObjectNode object)) {
                throw PosProblem.invalid();
            }
            return object;
        } catch (InvalidMediaTypeException invalidType) {
            throw unsupported();
        } catch (IOException invalidBody) {
            throw PosProblem.invalid();
        }
    }

    private static PosProblem unsupported() {
        return new PosProblem(415, "UNSUPPORTED_MEDIA_TYPE");
    }

    static String required(JsonNode json, String name) {
        var value = json.get(name);
        if (value == null || !value.isTextual() || value.textValue().isEmpty()) {
            throw PosProblem.invalid();
        }
        return value.textValue();
    }

    static String id(JsonNode json, String name) {
        return id(required(json, name));
    }

    static String id(String string) {
        if (string == null || !UUID_FORMAT.matcher(string).matches()) {
            throw PosProblem.invalid();
        }
        return string.toLowerCase(Locale.ROOT);
    }

    static String installation(JsonNode json) {
        String value = id(json, "installationId");
        var uuid = UUID.fromString(value);
        if (uuid.version() != 4 || uuid.variant() != 2) {
            throw PosProblem.invalid();
        }
        return value;
    }

    static String name(JsonNode body) {
        String raw = required(body, "name");
        String normalized = Normalizer.normalize(raw, Normalizer.Form.NFC).strip();
        if (raw.codePointCount(0, raw.length()) > 120 || normalized.isEmpty()
                || normalized.codePointCount(0, normalized.length()) > 120
                || raw.codePoints().anyMatch(point -> Character.isISOControl(point)
                        || point >= Character.MIN_SURROGATE && point <= Character.MAX_SURROGATE)) {
            throw PosProblem.invalid();
        }
        return normalized;
    }

    static void fields(JsonNode json, String... allowed) {
        var keys = new HashSet<String>();
        json.fieldNames().forEachRemaining(keys::add);
        if (!keys.equals(Set.copyOf(Arrays.asList(allowed)))) {
            throw PosProblem.invalid();
        }
    }

    static void editTag(String actual, String expected) {
        if (actual == null) {
            throw new PosProblem(428, "PRECONDITION_REQUIRED");
        }
        if (!EDIT_TAG.matcher(actual.strip()).matches()) {
            throw PosProblem.invalid();
        }
        if (!expected.equals(actual.strip())) {
            throw stale();
        }
    }

    static boolean notModified(String ifMatch, String ifNoneMatch, String current) {
        var strong = tags(ifMatch);
        var weak = tags(ifNoneMatch);
        if (ifMatch != null && !strong.contains("*") && !strong.contains(current)) {
            throw stale();
        }
        return weak.contains("*") || weak.contains(current) || weak.contains("W/" + current);
    }

    private static Set<String> tags(String value) {
        if (value == null) {
            return Set.of();
        }
        if (value.strip().equals("*")) {
            return Set.of("*");
        }
        var tags = new HashSet<String>();
        var matcher = ENTITY_TAG.matcher(value);
        int offset = 0;
        for (;;) {
            offset = skipOws(value, offset);
            if (!matcher.region(offset, value.length()).lookingAt()) {
                throw PosProblem.invalid();
            }
            tags.add(matcher.group());
            offset = skipOws(value, matcher.end());
            if (offset == value.length()) {
                return tags;
            }
            if (value.charAt(offset++) != ',') {
                throw PosProblem.invalid();
            }
        }
    }

    private static int skipOws(String text, int offset) {
        while (offset < text.length() && (text.charAt(offset) == ' ' || text.charAt(offset) == '\t')) {
            offset++;
        }
        return offset;
    }

    private static PosProblem stale() {
        return new PosProblem(412, "PRECONDITION_FAILED");
    }
}
