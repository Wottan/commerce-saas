package com.commercesaas.pos;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.ECFieldFp;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.TreeMap;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

final class PosCrypto {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final ECParameterSpec CURVE = curve();
    private static final BigInteger FIELD = ((ECFieldFp) CURVE.getCurve().getField()).getP();

    private PosCrypto() {
    }

    static byte[] canonical(JsonNode node) {
        var output = new ByteArrayOutputStream();
        try {
            try (var writer = JSON.createGenerator(output)) {
                write(writer, node);
            }
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("POS canonical serialization failed", failure);
        }
        return output.toByteArray();
    }

    private static void write(com.fasterxml.jackson.core.JsonGenerator writer, JsonNode node)
            throws java.io.IOException {
        if (node.isObject()) {
            var fields = new TreeMap<String, JsonNode>();
            node.properties().forEach(field -> fields.put(field.getKey(), field.getValue()));
            writer.writeStartObject();
            for (var field : fields.entrySet()) {
                writer.writeFieldName(field.getKey());
                write(writer, field.getValue());
            }
            writer.writeEndObject();
        } else if (node.isArray()) {
            writer.writeStartArray();
            for (var item : node) {
                write(writer, item);
            }
            writer.writeEndArray();
        } else if (node.isFloatingPointNumber()) {
            throw new IllegalArgumentException("Floating point values are outside the POS canonical profile");
        } else {
            writer.writeTree(node);
        }
    }

    static ObjectNode object() {
        return JSON.createObjectNode();
    }

    static byte[] signingBytes(JsonNode context) {
        var message = object();
        message.put("domain", "commerce.pos.proof.v1");
        message.set("challengeId", context.required("challengeId"));
        message.set("nonce", context.required("nonce"));
        message.set("purpose", context.required("purpose"));
        message.put("contextSha256", sha256(canonical(context)));
        return canonical(message);
    }

    static String nonce() {
        byte[] nonce = new byte[32];
        RANDOM.nextBytes(nonce);
        return encode(nonce);
    }

    static String sha256(byte[] input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input));
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("SHA-256 unavailable", failure);
        }
    }

    static byte[] mac(byte[] key, JsonNode node) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(canonical(node));
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("HmacSHA256 unavailable", failure);
        }
    }

    static String encode(byte[] input) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(input);
    }

    static byte[] decode(String input, int size) {
        try {
            byte[] bytes = Base64.getUrlDecoder().decode(input);
            if (bytes.length == size && encode(bytes).equals(input)) {
                return bytes;
            }
        } catch (IllegalArgumentException ignored) {
            // The HTTP contract uses one bounded error for malformed input.
        }
        throw PosProblem.invalid();
    }

    static PublicKey publicKey(String encoded) {
        byte[] bytes = decode(encoded, 65);
        BigInteger x = integer(bytes, 1, 33);
        BigInteger y = integer(bytes, 33, 65);
        BigInteger rhs = x.pow(3).add(CURVE.getCurve().getA().multiply(x)).add(CURVE.getCurve().getB());
        if (bytes[0] != 4 || x.compareTo(FIELD) >= 0 || y.compareTo(FIELD) >= 0
                || !y.pow(2).mod(FIELD).equals(rhs.mod(FIELD))) {
            throw PosProblem.invalid();
        }
        try {
            return KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(new ECPoint(x, y), CURVE));
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("P-256 key construction failed", failure);
        }
    }

    static boolean verify(String key, byte[] message, byte[] signature) {
        if (!scalar(integer(signature, 0, 32)) || !scalar(integer(signature, 32, 64))) {
            return false;
        }
        try {
            var verifier = Signature.getInstance("SHA256withECDSAinP1363Format");
            verifier.initVerify(publicKey(key));
            verifier.update(message);
            return verifier.verify(signature);
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("P-256 verification failed", failure);
        }
    }

    private static boolean scalar(BigInteger value) {
        return value.signum() > 0 && value.compareTo(CURVE.getOrder()) < 0;
    }

    private static BigInteger integer(byte[] value, int from, int to) {
        return new BigInteger(1, Arrays.copyOfRange(value, from, to));
    }

    private static ECParameterSpec curve() {
        try {
            var parameters = AlgorithmParameters.getInstance("EC");
            parameters.init(new ECGenParameterSpec("secp256r1"));
            return parameters.getParameterSpec(ECParameterSpec.class);
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("P-256 unavailable", failure);
        }
    }
}
