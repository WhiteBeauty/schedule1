package com.karyakina.service;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Date;

/** JWT API: subject — логин, обязательный срок действия, подпись только HS256. */
@Service
public class JwtService {
    private final SecretKey key;
    private final long expirationMinutes;
    private final Clock clock;

    public JwtService(String secret, long expirationMinutes) {
        this(secret, expirationMinutes, Clock.systemUTC());
    }

    @Autowired
    public JwtService(@Value("${jwt.secret}") String secret,
                      @Value("${jwt.expiration-minutes:60}") long expirationMinutes, Clock clock) {
        if (expirationMinutes <= 0) throw new IllegalArgumentException("Срок JWT должен быть положительным");
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expirationMinutes = expirationMinutes;
        this.clock = clock;
    }

    public String generateToken(String username) {
        if (username == null || username.isBlank()) throw new IllegalArgumentException("Не указан логин для JWT");
        var now = clock.instant();
        return Jwts.builder().subject(username).issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(Duration.ofMinutes(expirationMinutes))))
                .signWith(key, Jwts.SIG.HS256).compact();
    }

    public String extractUsername(String token) { return parseClaims(token).getSubject(); }

    public boolean isTokenValid(String token, String expectedUsername) {
        try {
            return parseClaims(token).getSubject().equals(expectedUsername);
        } catch (JwtException | IllegalArgumentException exception) {
            return false;
        }
    }

    private Claims parseClaims(String token) {
        var signed = Jwts.parser().verifyWith(key).clock(() -> Date.from(clock.instant()))
                .build().parseSignedClaims(token);
        if (!"HS256".equals(signed.getHeader().getAlgorithm())) {
            throw new io.jsonwebtoken.UnsupportedJwtException("Разрешён только HS256");
        }
        Claims claims = signed.getPayload();
        if (claims.getSubject() == null || claims.getSubject().isBlank() || claims.getExpiration() == null
                || !claims.getExpiration().toInstant().isAfter(clock.instant())) {
            throw new MalformedJwtException("В JWT должны быть логин и действующий срок");
        }
        return claims;
    }
}
