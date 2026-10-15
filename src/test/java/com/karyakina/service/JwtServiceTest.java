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
}
