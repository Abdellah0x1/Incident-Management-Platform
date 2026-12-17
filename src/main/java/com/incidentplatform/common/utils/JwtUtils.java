package com.incidentplatform.common.utils;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.util.WebUtils;

import javax.crypto.SecretKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;

@Component
public class JwtUtils {

    private final SecretKey key;
    private final String cookieName;
    private final Duration lifetime;
    private final boolean secure;

    public JwtUtils(@Value("${jwt.secret}") String secret,
                    @Value("${jwt.cookieName}") String cookieName,
                    @Value("${jwt.expiration}") long expirationMs,
                    @Value("${jwt.cookieSecure}") boolean secure) {
        try {
            this.key = Keys.hmacShaKeyFor(Base64.getUrlDecoder().decode(secret));
        } catch (IllegalArgumentException | JwtException invalid) {
            throw new IllegalArgumentException("JWT_SECRET must encode at least 32 bytes using Base64URL");
        }
        if (expirationMs < 1000) {
            throw new IllegalArgumentException("JWT_EXPIRATION_MS must be at least 1000");
        }
        this.cookieName = cookieName;
        this.lifetime = Duration.ofMillis(expirationMs);
        this.secure = secure;
    }

    public ResponseCookie getJwtCookie(String email) {
        Instant now = Instant.now();
        String token = Jwts.builder().subject(email).issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(lifetime))).signWith(key).compact();
        return cookie(token, lifetime);
    }

    public ResponseCookie getCleanJwtCookie() {
        return cookie("", Duration.ZERO);
    }

    private ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(cookieName, value).path("/api").maxAge(maxAge)
                .httpOnly(true).secure(secure).sameSite("Lax").build();
    }

    public String getAuthenticatedEmail(HttpServletRequest request) {
        Cookie cookie = WebUtils.getCookie(request, cookieName);
        if (cookie == null) {
            return null;
        }
        try {
            return Jwts.parser().verifyWith(key).build().parseSignedClaims(cookie.getValue())
                    .getPayload().getSubject();
        } catch (JwtException | IllegalArgumentException invalid) {
            return null;
        }
    }
}
