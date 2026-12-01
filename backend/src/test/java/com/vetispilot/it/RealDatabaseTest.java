package com.vetispilot.it;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vetispilot.channel.HmacSigner;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Base of the integration tests: the whole application against a real PostgreSQL 16 in a throw-away Docker container.
 * Flyway runs every migration (V1 – V10, with the demo data), so the tests see exactly what a fresh installation sees –
 * including the triggers, the "second lock" behind the backend.
 *
 * <p>The container is started once and shared by all test classes (Testcontainers removes it afterwards).
 * Without Docker the tests are skipped, not failed.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers(disabledWithoutDocker = true)
abstract class RealDatabaseTest {

    /** Test-only keys, used for nothing else. */
    static final String CHANNEL_KEY_HTGO = "it-only-htgo-key-0123456789abcdef";
    static final String CHANNEL_KEY_GK = "it-only-gk-key-0123456789abcdef";

    @ServiceConnection
    static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:16-alpine");

    static {
        DB.start();
    }

    @DynamicPropertySource
    static void testSecrets(DynamicPropertyRegistry r) {
        r.add("vetispilot.security.jwt-secret", () -> "it-only-jwt-secret-0123456789abcdef0123456789abcdef");
        r.add("vetispilot.channels.secrets.HTGO", () -> CHANNEL_KEY_HTGO);
        r.add("vetispilot.channels.secrets.GK", () -> CHANNEL_KEY_GK);
    }

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcTemplate sql;

    final ObjectMapper json = new ObjectMapper();

    /** A demo account from db/demo (V3). */
    String login(String email, String password) {
        var res = send(HttpMethod.POST, "/api/v1/auth/login", null, "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
        return res.body().path("token").asText(null);
    }

    String nadia() {
        return login("nadia.brenner@lindenkorb.example", "Nadia#2026");
    }

    long branchId() {
        return sql.queryForObject("SELECT id FROM branches WHERE name = 'Berlin-Spandau'", Long.class);
    }

    record Res(int status, JsonNode body) { }

    Res send(HttpMethod method, String path, String token, String body) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            h.setBearerAuth(token);
        }
        return exchange(method, path, h, body);
    }

    /** A request from a channel, signed like the real channel would: HMAC-SHA256 over "timestamp.body". */
    Res channel(String code, String path, String body, boolean wrongSignature) {
        String key = "GK".equals(code) ? CHANNEL_KEY_GK : CHANNEL_KEY_HTGO;
        String ts = String.valueOf(Instant.now().getEpochSecond());
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.set("X-VP-Timestamp", ts);
        h.set("X-VP-Signature", HmacSigner.sign(wrongSignature ? key + "x" : key, ts, body));
        return exchange(HttpMethod.POST, "/api/v1/channels/" + code + path, h, body);
    }

    private Res exchange(HttpMethod method, String path, HttpHeaders h, String body) {
        var r = http.exchange(path, method, new HttpEntity<>(body, h), String.class);
        try {
            return new Res(r.getStatusCode().value(), r.getBody() == null ? json.createObjectNode() : json.readTree(r.getBody()));
        } catch (Exception e) {
            throw new IllegalStateException("No JSON: " + r.getBody(), e);
        }
    }
}
