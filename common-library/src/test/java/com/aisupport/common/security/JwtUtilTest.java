package com.aisupport.common.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Date;

import javax.crypto.SecretKey;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.UnsupportedJwtException;
import io.jsonwebtoken.io.Encoders;

class JwtUtilTest {

    private SecretKey secretKey;
    private JwtUtil jwtUtil;

    @BeforeEach
    void setUp() {
        secretKey = Jwts.SIG.HS256.key().build();
        jwtUtil = new JwtUtil(Encoders.BASE64.encode(secretKey.getEncoded()));
    }

    @Test
    void shouldAcceptValidTokenWithExpectedIssuerAndAudience() {
        String token = Jwts.builder()
                .issuer(SecurityConstants.JWT_ISSUER)
                .audience().add(SecurityConstants.JWT_AUDIENCE).and()
                .subject("42")
                .claim("role", "ROLE_ADMIN")
                .expiration(Date.from(Instant.now().plusSeconds(60)))
                .signWith(secretKey)
                .compact();

        assertTrue(jwtUtil.isTokenValid(token));
        Claims claims = jwtUtil.parseClaims(token);
        assertEquals("42", claims.getSubject());
        assertEquals("ROLE_ADMIN", claims.get("role", String.class));
    }

    @Test
    void shouldRejectWrongIssuerOrAudience() {
        String wrongIssuer = Jwts.builder()
                .issuer("wrong-issuer")
                .audience().add(SecurityConstants.JWT_AUDIENCE).and()
                .subject("42")
                .expiration(Date.from(Instant.now().plusSeconds(60)))
                .signWith(secretKey)
                .compact();

        String wrongAudience = Jwts.builder()
                .issuer(SecurityConstants.JWT_ISSUER)
                .audience().add("wrong-audience").and()
                .subject("42")
                .expiration(Date.from(Instant.now().plusSeconds(60)))
                .signWith(secretKey)
                .compact();

        assertFalse(jwtUtil.isTokenValid(wrongIssuer));
        assertFalse(jwtUtil.isTokenValid(wrongAudience));
    }

    @Test
    void shouldAllowWithinClockSkewAndRejectBeyondClockSkew() {
        String withinSkew = Jwts.builder()
                .issuer(SecurityConstants.JWT_ISSUER)
                .audience().add(SecurityConstants.JWT_AUDIENCE).and()
                .subject("42")
                .expiration(Date.from(Instant.now().minusSeconds(10)))
                .signWith(secretKey)
                .compact();

        String beyondSkew = Jwts.builder()
                .issuer(SecurityConstants.JWT_ISSUER)
                .audience().add(SecurityConstants.JWT_AUDIENCE).and()
                .subject("42")
                .expiration(Date.from(Instant.now().minusSeconds(45)))
                .signWith(secretKey)
                .compact();

        assertTrue(jwtUtil.isTokenValid(withinSkew));
        assertFalse(jwtUtil.isTokenValid(beyondSkew));
    }

    @Test
    void shouldRejectCompressedSignedTokens() {
        String defToken = Jwts.builder()
                .issuer(SecurityConstants.JWT_ISSUER)
                .audience().add(SecurityConstants.JWT_AUDIENCE).and()
                .subject("42")
                .expiration(Date.from(Instant.now().plusSeconds(60)))
                .compressWith(Jwts.ZIP.DEF)
                .signWith(secretKey)
                .compact();

        String gzipToken = Jwts.builder()
                .issuer(SecurityConstants.JWT_ISSUER)
                .audience().add(SecurityConstants.JWT_AUDIENCE).and()
                .subject("42")
                .expiration(Date.from(Instant.now().plusSeconds(60)))
                .compressWith(Jwts.ZIP.GZIP)
                .signWith(secretKey)
                .compact();

        assertThrows(UnsupportedJwtException.class, () -> jwtUtil.parseClaims(defToken));
        assertThrows(UnsupportedJwtException.class, () -> jwtUtil.parseClaims(gzipToken));
        assertFalse(jwtUtil.isTokenValid(defToken));
        assertFalse(jwtUtil.isTokenValid(gzipToken));
    }

    @Test
    void shouldRejectCompressedEncryptedToken() {
        SecretKey encryptionKey = Jwts.ENC.A256GCM.key().build();
        String jweToken = Jwts.builder()
                .issuer(SecurityConstants.JWT_ISSUER)
                .audience().add(SecurityConstants.JWT_AUDIENCE).and()
                .subject("42")
                .expiration(Date.from(Instant.now().plusSeconds(60)))
                .compressWith(Jwts.ZIP.DEF)
                .encryptWith(encryptionKey, Jwts.ENC.A256GCM)
                .compact();

        assertThrows(UnsupportedJwtException.class, () -> jwtUtil.parseClaims(jweToken));
        assertFalse(jwtUtil.isTokenValid(jweToken));
    }
}
