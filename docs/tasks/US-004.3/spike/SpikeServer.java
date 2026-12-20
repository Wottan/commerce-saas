import com.sun.net.httpserver.*;
import javax.net.ssl.*;
import java.io.*;
import java.math.BigInteger;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.spec.*;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.*;

class SpikeServer {
    static final String DOMAIN = "commerce.pos.proof.v1";
    static final SecureRandom RANDOM = new SecureRandom();
    static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    static final DateTimeFormatter TIMESTAMP = new DateTimeFormatterBuilder().appendInstant(3).toFormatter();
    static final Map<String, Challenge> CHALLENGES = new HashMap<>();
    static final Map<String, Registration> REGISTRATIONS = new HashMap<>();
    static final String TENANT = UUID.randomUUID().toString();
    static final String STORE = UUID.randomUUID().toString();
    static final String ACTOR = UUID.randomUUID().toString();
    static final String SESSION = B64.encodeToString(random32());

    record Registration(byte[] key, int generation) {}
    record Challenge(String installation, String purpose, Instant expiresAt, byte[] currentKey,
                     byte[] candidateKey, int generation, byte[] signingInput) {}

    public static void main(String[] args) throws Exception {
        var store = KeyStore.getInstance("PKCS12");
        char[] password = Objects.requireNonNull(System.getenv("POS_SPIKE_CERT_PASSWORD")).toCharArray();
        try (InputStream in = Files.newInputStream(Path.of(args[0]))) {
            store.load(in, password);
        }
        KeyManagerFactory managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        managers.init(store, password);
        Arrays.fill(password, '\0');
        var tls = SSLContext.getInstance("TLS");
        tls.init(managers.getKeyManagers(), null, RANDOM);
        var server = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(tls));
        server.setExecutor(java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor());
        Path fixture = Path.of(args[1]);
        server.createContext("/", exchange -> {
            try {
                handle(exchange, fixture);
            } catch (Exception unexpected) {
                reply(exchange, 500, "text/plain", "FIXTURE_ERROR".getBytes(StandardCharsets.UTF_8));
            } finally {
                exchange.close();
            }
        });
        server.start();
        System.out.println("READY " + server.getAddress().getPort());
    }

    static void handle(HttpExchange exchange, Path fixture) throws Exception {
        String path = exchange.getRequestURI().getPath();
        if ("POST".equals(exchange.getRequestMethod())) {
            var input = new String(exchange.getRequestBody().readNBytes(1536), StandardCharsets.US_ASCII).split("\\|", -1);
            String result = switch (path) {
                case "/challenge" -> issue(input);
                case "/proof" -> consume(input);
                case "/status" -> status(input[0]);
                default -> "UNKNOWN";
            };
            reply(exchange, 200, "text/plain", result.getBytes(StandardCharsets.UTF_8));
            return;
        }
        switch (path) {
            case "/" -> reply(exchange, 200, "text/html", Files.readAllBytes(fixture.resolve("index.html")));
            case "/fixture.js" -> reply(exchange, 200, "text/javascript", Files.readAllBytes(fixture.resolve("fixture.js")));
            case "/manifest.webmanifest" -> reply(exchange, 200, "application/manifest+json",
                    Files.readAllBytes(fixture.resolve("manifest.webmanifest")));
            case "/icon.png" -> reply(exchange, 200, "image/png", icon());
            case "/worker.js" -> reply(exchange, 200, "text/javascript",
                    "self.addEventListener('fetch', () => {});".getBytes(StandardCharsets.UTF_8));
            default -> reply(exchange, 404, "text/plain", new byte[0]);
        }
    }

    static synchronized String issue(String[] input) throws Exception {
        String purpose = input[0];
        String installation = UUID.fromString(input[1]).toString();
        var previous = REGISTRATIONS.get(installation);
        byte[] current = previous == null ? decode(input[2], 65) : previous.key;
        byte[] candidate = purpose.equals("ROTATE") ? decode(input[3], 65) : null;
        int generation = previous == null ? 0 : previous.generation;
        if ((purpose.equals("ENROLL")) != (previous == null)) return "STATE";
        Instant now = Instant.now();
        Instant expires = now.plusMillis(Long.parseLong(input[4]));
        String id = UUID.randomUUID().toString();
        String nonce = B64.encodeToString(random32());
        var context = new TreeMap<String, String>();
        context.put("actorId", ACTOR);
        context.put("assignmentRevision", "0");
        context.put("candidateKeySha256", candidate == null ? null : hash(candidate));
        context.put("challengeId", id);
        context.put("credentialGeneration", Integer.toString(generation));
        context.put("currentKeySha256", hash(current));
        context.put("domain", DOMAIN);
        context.put("effectiveRole", "ADMIN");
        context.put("expiresAt", TIMESTAMP.format(expires));
        context.put("globalEpoch", "1");
        context.put("installationId", installation);
        context.put("intentId", purpose.equals("ENROLL") ? UUID.randomUUID().toString() : null);
        context.put("issuedAt", TIMESTAMP.format(now));
        context.put("lifecycleGeneration", previous == null ? "0" : "1");
        context.put("membershipEpoch", "1");
        context.put("nonce", nonce);
        context.put("purpose", purpose);
        context.put("registerId", null);
        context.put("sessionBinding", SESSION);
        context.put("storeId", STORE);
        context.put("tenantId", TENANT);
        context.put("terminalId", previous == null ? null : installation);
        context.put("terminalRevision", previous == null ? null : Integer.toString(generation));
        byte[] signingInput = canonical(new TreeMap<>(Map.of(
                "challengeId", id, "contextSha256", hash(canonical(context)), "domain", DOMAIN,
                "nonce", nonce, "purpose", purpose)));
        CHALLENGES.put(id, new Challenge(installation, purpose, expires, current, candidate, generation, signingInput));
        return id + "|" + B64.encodeToString(signingInput);
    }

    static synchronized String consume(String[] input) throws Exception {
        Challenge challenge = CHALLENGES.get(input[0]);
        if (challenge == null) return "USED";
        if (!Instant.now().isBefore(challenge.expiresAt)) return "EXPIRED";
        if (!verify(challenge.currentKey, challenge.signingInput, decode(input[1], 64))) return "BAD_PROOF";
        var registration = REGISTRATIONS.get(challenge.installation);
        int generation = registration == null ? 0 : registration.generation;
        if (generation != challenge.generation) return "STALE";
        if (challenge.purpose.equals("ROTATE")) {
            if (!verify(challenge.candidateKey, challenge.signingInput, decode(input[2], 64))) return "BAD_PROOF";
            REGISTRATIONS.put(challenge.installation, new Registration(challenge.candidateKey, generation + 1));
        } else if (challenge.purpose.equals("ENROLL")) {
            REGISTRATIONS.put(challenge.installation, new Registration(challenge.currentKey, 1));
        }
        CHALLENGES.remove(input[0]);
        return "APPLIED";
    }

    static synchronized String status(String id) throws Exception {
        var registration = REGISTRATIONS.get(id);
        return registration == null ? "UNREGISTERED" : registration.generation + "|" + hash(registration.key);
    }

    static boolean verify(byte[] point, byte[] message, byte[] proof) throws Exception {
        if (point[0] != 4) return false;
        var parameters = AlgorithmParameters.getInstance("EC");
        parameters.init(new ECGenParameterSpec("secp256r1"));
        var spec = parameters.getParameterSpec(ECParameterSpec.class);
        BigInteger p = ((ECFieldFp) spec.getCurve().getField()).getP();
        var x = new BigInteger(1, Arrays.copyOfRange(point, 1, 33));
        var y = new BigInteger(1, Arrays.copyOfRange(point, 33, 65));
        if (x.compareTo(p) >= 0 || y.compareTo(p) >= 0 || !y.pow(2).mod(p).equals(x.pow(3)
                .add(spec.getCurve().getA().multiply(x)).add(spec.getCurve().getB()).mod(p))) return false;
        var r = new BigInteger(1, Arrays.copyOfRange(proof, 0, 32));
        var s = new BigInteger(1, Arrays.copyOfRange(proof, 32, 64));
        if (r.signum() < 1 || s.signum() < 1 || r.compareTo(spec.getOrder()) >= 0 || s.compareTo(spec.getOrder()) >= 0) return false;
        var key = KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(new ECPoint(x, y), spec));
        var verifier = Signature.getInstance("SHA256withECDSAinP1363Format");
        verifier.initVerify(key);
        verifier.update(message);
        return verifier.verify(proof);
    }

    // All keys and values are controlled ASCII protocol fields with no escapes.
    static byte[] canonical(TreeMap<String, String> fields) {
        var json = new StringJoiner(",", "{", "}");
        fields.forEach((key, value) -> json.add("\"" + key + "\":" + (value == null ? "null" : "\"" + value + "\"")));
        return json.toString().getBytes(StandardCharsets.UTF_8);
    }

    static byte[] decode(String encoded, int length) {
        byte[] decoded = Base64.getUrlDecoder().decode(encoded);
        if (decoded.length != length || !B64.encodeToString(decoded).equals(encoded)) throw new IllegalArgumentException();
        return decoded;
    }

    static byte[] random32() {
        byte[] result = new byte[32];
        RANDOM.nextBytes(result);
        return result;
    }

    static String hash(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    static byte[] icon() throws IOException {
        var img = new java.awt.image.BufferedImage(512, 512, java.awt.image.BufferedImage.TYPE_INT_RGB);
        var graphics = img.createGraphics();
        graphics.setColor(java.awt.Color.BLUE);
        graphics.fillRect(0, 0, 512, 512);
        graphics.dispose();
        var buffer = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(img, "png", buffer);
        return buffer.toByteArray();
    }

    static void reply(HttpExchange exchange, int code, String type, byte[] body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(code, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }
}
