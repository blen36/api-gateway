package com.example.apigateway;

import com.example.apigateway.config.JwtConfig;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import com.sun.net.httpserver.HttpServer;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.JWKSet;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ApiGatewayApplicationTests {

    private HttpServer jwks;
    private final AtomicReference<String> publicKeys = new AtomicReference<>();

	private KeyPair keyPair;
	private ReactiveJwtDecoder decoder;

	@BeforeEach
	void setUp() throws Exception {
		keyPair = generateKeyPair();

        publish(keyPair);
        jwks = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        jwks.createContext("/.well-known/jwks.json", exchange -> {
            byte[] body = publicKeys.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (var output = exchange.getResponseBody()) { output.write(body); }
        });
        jwks.start();
        decoder = new JwtConfig().jwtDecoder(
                "http://127.0.0.1:" + jwks.getAddress().getPort() + "/.well-known/jwks.json",
                "authentication-service", "java-advanced-api");
    }

    @AfterEach
    void stopJwks() { if (jwks != null) jwks.stop(0); }

    private void publish(KeyPair pair) throws Exception {
        publicKeys.set(new JWKSet(new RSAKey.Builder((RSAPublicKey) pair.getPublic())
                .keyIDFromThumbprint().build()).toString());
    }

    @Test
    void reloadsJwksWhenAuthRotatesToAnUnknownKeyId() throws Exception {
        decode(token(keyPair, claims -> {}));
        KeyPair rotated = generateKeyPair();
        publish(rotated);
        assertEquals("10", decode(token(rotated, claims -> {})).getSubject());
    }

	@Test
	void acceptsValidAccessToken() {
		Jwt jwt = decode(token(keyPair, claims -> {}));

		assertNotNull(jwt);
		assertEquals("10", jwt.getSubject());
		assertEquals("USER", jwt.getClaimAsString("role"));
	}

	@Test
	void rejectsExpiredToken() {
		String token = token(keyPair, claims -> claims
				.issuedAt(Instant.now().minusSeconds(120))
				.notBefore(Instant.now().minusSeconds(120))
				.expiresAt(Instant.now().minusSeconds(60))
		);

		assertThrows(JwtException.class, () -> decode(token));
	}

	@Test
	void rejectsRefreshToken() {
		String token = token(keyPair, claims -> claims.claim("tokenType", "refresh"));

		assertThrows(JwtException.class, () -> decode(token));
	}

	@Test
	void rejectsWrongIssuer() {
		String token = token(keyPair, claims -> claims.issuer("another-service"));

		assertThrows(JwtException.class, () -> decode(token));
	}

	@Test
	void rejectsWrongAudience() {
		String token = token(keyPair, claims -> claims.audience(List.of("another-api")));

		assertThrows(JwtException.class, () -> decode(token));
	}

	@Test
	void rejectsWrongSignature() throws Exception {
		String token = token(generateKeyPair(), claims -> {});

		assertThrows(JwtException.class, () -> decode(token));
	}

	@Test
	void rejectsMismatchedUserId() {
		String token = token(keyPair, claims -> claims.claim("user_id", 20L));

		assertThrows(JwtException.class, () -> decode(token));
	}

	private Jwt decode(String token) {
		return decoder.decode(token).block(Duration.ofSeconds(5));
	}

	private String token(
			KeyPair signingKeyPair,
			Consumer<JwtClaimsSet.Builder> customize
	) {
		Instant now = Instant.now();

		JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
				.issuer("authentication-service")
				.audience(List.of("java-advanced-api"))
				.subject("10")
				.id(UUID.randomUUID().toString())
				.issuedAt(now.minusSeconds(1))
				.notBefore(now.minusSeconds(1))
				.expiresAt(now.plusSeconds(300))
				.claim("user_id", 10L)
				.claim("role", "USER")
				.claim("tokenType", "access");

		customize.accept(claims);

		NimbusJwtEncoder encoder = NimbusJwtEncoder.withKeyPair(
				(RSAPublicKey) signingKeyPair.getPublic(),
				(RSAPrivateKey) signingKeyPair.getPrivate()
		).build();

		JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256)
                .keyId(keyId(signingKeyPair))
				.type("JWT")
				.build();

		return encoder.encode(JwtEncoderParameters.from(header, claims.build()))
				.getTokenValue();
	}

    private String keyId(KeyPair pair) {
        try {
            return new RSAKey.Builder((RSAPublicKey) pair.getPublic()).keyIDFromThumbprint().build().getKeyID();
        } catch (Exception ex) { throw new IllegalStateException(ex); }
    }

	private KeyPair generateKeyPair() throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		return generator.generateKeyPair();
	}
}