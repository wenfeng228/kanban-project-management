package com.kanban.security;

import com.kanban.persistence.UserEntity;
import com.kanban.persistence.UserRepository;
import com.kanban.support.DomainException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.security.Keys;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class JwtService {
    private static final long MAX_SAFE_ID = 9_007_199_254_740_991L;
    private final SecretKey key;
    private final UserRepository users;

    public record IssuedToken(String token, Instant expiresAt) {
    }

    public JwtService(@Value("${kanban.jwt-secret}") String encodedSecret, UserRepository users) {
        byte[] secret;
        try {
            secret = Base64.getDecoder().decode(encodedSecret);
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("JWT_SECRET must be Base64 encoded", exception);
        }
        if (secret.length < 32) {
            throw new IllegalStateException("JWT_SECRET must decode to at least 32 bytes");
        }
        this.key = Keys.hmacShaKeyFor(secret);
        this.users = users;
    }

    public IssuedToken issue(OwnerPrincipal owner) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(60, ChronoUnit.MINUTES);
        String token = Jwts.builder()
                .subject(owner.ownerId().toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        return new IssuedToken(token, expiresAt);
    }

    public OwnerPrincipal verify(String token) {
        try {
            var claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(token);
            if (!Jwts.SIG.HS256.getId().equals(claims.getHeader().getAlgorithm())) {
                throw DomainException.unauthenticated();
            }
            var body = claims.getPayload();
            if (body.getIssuedAt() == null || body.getExpiration() == null
                    || body.getIssuedAt().after(new Date()) || body.getSubject() == null) {
                throw DomainException.unauthenticated();
            }
            long ownerId = Long.parseLong(body.getSubject());
            if (ownerId <= 0 || ownerId > MAX_SAFE_ID) {
                throw DomainException.unauthenticated();
            }
            UserEntity owner = users.findById(ownerId).orElseThrow(DomainException::unauthenticated);
            return new OwnerPrincipal(owner.getId(), owner.getUsername());
        } catch (JwtException | IllegalArgumentException exception) {
            throw DomainException.unauthenticated();
        }
    }
}
