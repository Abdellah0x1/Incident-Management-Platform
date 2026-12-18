package com.incidentplatform.common.utils;

import com.incidentplatform.identity.entity.User;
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
import java.util.UUID;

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

    public ResponseCookie getJwtCookie(User user) {
        Instant now = Instant.now();
        String token = Jwts.builder().id(UUID.randomUUID().toString()).subject(user.getId().toString())
                .claim("gen", user.getSessionGeneration()).issuedAt(Date.from(now))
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

    public record Session(long userId, long generation) {}

    public Session getSession(HttpServletRequest request) {
        Cookie cookie = WebUtils.getCookie(request, cookieName);
        if (cookie == null) {
            return null;
        }
        try {
            var claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(cookie.getValue()).getPayload();
            long id = Long.parseLong(claims.getSubject());
            Long generation = claims.get("gen", Long.class);
            if (id <= 0 || generation == null || generation < 0 || claims.getExpiration() == null) {
                return null;
            }
            return new Session(id, generation);
        } catch (JwtException | IllegalArgumentException invalid) {
            return null;
        }
    }
}
