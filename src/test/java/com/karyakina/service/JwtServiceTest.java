package com.karyakina.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtServiceTest {

    private final JwtService jwtService = new JwtService(
            "test-secret-key-for-jwt-must-be-at-least-32-bytes-long", 60);

    @Test
    void generatedTokenRoundTripsToSameUsername() {
        String token = jwtService.generateToken("operator");

        assertEquals("operator", jwtService.extractUsername(token));
    }

    @Test
    void tokenIsValidForItsOwnUsername() {
        String token = jwtService.generateToken("operator");

        assertTrue(jwtService.isTokenValid(token, "operator"));
    }

    @Test
    void tokenIsNotValidForADifferentUsername() {
        String token = jwtService.generateToken("operator");

        assertFalse(jwtService.isTokenValid(token, "someone-else"));
    }

    @Test
    void garbageTokenIsNotValid() {
        assertFalse(jwtService.isTokenValid("not-a-real-token", "operator"));
    }

    @Test
    void tokenSignedWithADifferentSecretIsRejected() {
        JwtService otherService = new JwtService(
                "a-completely-different-secret-key-also-32-bytes-plus", 60);
        String tokenFromOtherService = otherService.generateToken("operator");

        assertFalse(jwtService.isTokenValid(tokenFromOtherService, "operator"));
    }

    @Test
    void signingAlgorithmIsExactlyHs256EvenWithALongSecret() {
        String token=jwtService.generateToken("operator");
        String header=new String(java.util.Base64.getUrlDecoder().decode(token.split("\\.")[0]),java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(header.contains("HS256"));
        var key=io.jsonwebtoken.security.Keys.hmacShaKeyFor("test-secret-key-for-jwt-must-be-at-least-32-bytes-long".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        // Другой поддерживаемый библиотекой алгоритм не разрешается автоматически.
        String hs384=io.jsonwebtoken.Jwts.builder().subject("operator").expiration(new java.util.Date(System.currentTimeMillis()+60000))
                .signWith(key,io.jsonwebtoken.Jwts.SIG.HS384).compact();
        assertFalse(jwtService.isTokenValid(hs384,"operator"));
    }

    @Test
    void expirationIsAbsoluteAndMissingExpiryIsRejected() {
        var instant=java.time.Instant.parse("2026-12-05T12:00:00Z");
        String secret="test-secret-key-for-jwt-must-be-at-least-32-bytes-long";
        var issued=new JwtService(secret,60,java.time.Clock.fixed(instant,java.time.ZoneOffset.UTC));
        String token=issued.generateToken("operator");
        assertTrue(new JwtService(secret,60,java.time.Clock.fixed(instant.plusSeconds(3599),java.time.ZoneOffset.UTC)).isTokenValid(token,"operator"));
        assertFalse(new JwtService(secret,60,java.time.Clock.fixed(instant.plusSeconds(3600),java.time.ZoneOffset.UTC)).isTokenValid(token,"operator"));
        var key=io.jsonwebtoken.security.Keys.hmacShaKeyFor(secret.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String noExpiry=io.jsonwebtoken.Jwts.builder().subject("operator").signWith(key,io.jsonwebtoken.Jwts.SIG.HS256).compact();
        assertFalse(issued.isTokenValid(noExpiry,"operator"));
        String noSubject=io.jsonwebtoken.Jwts.builder().expiration(java.util.Date.from(instant.plusSeconds(60))).signWith(key,io.jsonwebtoken.Jwts.SIG.HS256).compact();
        assertFalse(issued.isTokenValid(noSubject,"operator"));
    }
}
