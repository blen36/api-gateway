package com.example.apigateway;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "gateway.registration-key=01234567890123456789012345678901")
class GatewayHttpTest {
    private static final HttpServer upstream = startServer();
    private static final AtomicReference<String> seenPath = new AtomicReference<>();
    private static final AtomicReference<String> seenAuthorization = new AtomicReference<>();
    private static final AtomicReference<String> seenRegistrationKey = new AtomicReference<>();
    @Value("${local.server.port}") int port;
    @MockitoBean ReactiveJwtDecoder decoder;
    private WebTestClient http;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry props) {
        for (String service : new String[]{"auth", "user", "order", "payment"}) {
            props.add("gateway.services." + service + "-url",
                    () -> "http://127.0.0.1:" + upstream.getAddress().getPort());
        }
    }

    private static HttpServer startServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                seenPath.set(exchange.getRequestURI().getPath());
                seenAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
                seenRegistrationKey.set(exchange.getRequestHeaders().getFirst("X-Registration-Key"));
                exchange.getRequestBody().readAllBytes();
                byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                try (var output = exchange.getResponseBody()) { output.write(body); }
            });
            server.start();
            return server;
        } catch (Exception ex) { throw new IllegalStateException(ex); }
    }

    @BeforeEach void setup() {
        http = WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
        when(decoder.decode("expired")).thenReturn(Mono.error(new BadJwtException("Expired")));
        Jwt valid = Jwt.withTokenValue("valid").header("alg", "RS256").subject("1")
                .claim("role", "USER").issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        when(decoder.decode("valid")).thenReturn(Mono.just(valid));
        seenPath.set(null);
    }

    @AfterAll static void stop() { upstream.stop(0); }

    @Test void refreshWorksWithoutAccessToken() {
        http.post().uri("/api/auth/refresh").bodyValue(java.util.Map.of("refreshToken", "refresh"))
                .exchange().expectStatus().isOk();
        Assertions.assertEquals("/api/auth/refresh", seenPath.get());
        verifyNoInteractions(decoder);
    }

    @Test void refreshIgnoresExpiredAccessHeaderAndDoesNotForwardIt() {
        http.post().uri("/api/auth/refresh").header("Authorization", "Bearer expired")
                .bodyValue(java.util.Map.of("refreshToken", "refresh")).exchange().expectStatus().isOk();
        Assertions.assertNull(seenAuthorization.get());
        verifyNoInteractions(decoder);
    }

    @Test void protectedResourcesRejectMissingAndExpiredTokens() {
        http.get().uri("/api/orders").exchange().expectStatus().isUnauthorized();
        http.get().uri("/api/orders").header("Authorization", "Bearer expired")
                .exchange().expectStatus().isUnauthorized();
        Assertions.assertNull(seenPath.get());
    }

    @Test void allRoutesPreserveCanonicalPathsAndStripProvisioningHeader() {
        for (String path : new String[]{"/api/users/1", "/api/cards/2", "/api/orders/3", "/api/items/4", "/api/payments/5", "/api/auth/validate"}) {
            http.get().uri(path).header("Authorization", "Bearer valid")
                    .header("X-Registration-Key", "untrusted-client-input").exchange().expectStatus().isOk();
            Assertions.assertEquals(path, seenPath.get());
            Assertions.assertEquals("Bearer valid", seenAuthorization.get());
            Assertions.assertNull(seenRegistrationKey.get());
        }
    }

    @Test void credentialsAndInternalEndpointsAreNotExposed() {
        for (String path : new String[]{"/api/auth/credentials", "/internal/users"}) {
            http.post().uri(path).header("Authorization", "Bearer valid").exchange().expectStatus().isForbidden();
        }
        Assertions.assertNull(seenPath.get());
    }

    @Test void readinessIsAvailableToKubernetes() {
        http.get().uri("/actuator/health/readiness").exchange().expectStatus().isOk();
    }
}
