package com.bankati.switching.security;

import java.nio.charset.StandardCharsets;
import java.util.Set;

import javax.crypto.SecretKey;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.bankati.switching.core.SwitchException;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

/** Revérifie le JWT du socle : un appel direct au service ne contourne pas la passerelle. */
@Component
public class AdminAccess {

    private final JwtParser parser;

    public AdminAccess(@Value("${bankati.jwt.secret}") String secret) {
        SecretKey key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.parser = Jwts.parser().verifyWith(key).build();
    }

    public void require(String authorization, String... roles) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw new SwitchException(401, "UNAUTHENTICATED", "Authentification requise");
        }
        String role;
        try {
            role = parser.parseSignedClaims(authorization.substring(7).trim()).getPayload().get("role", String.class);
        } catch (JwtException | IllegalArgumentException e) {
            throw new SwitchException(401, "UNAUTHENTICATED", "Authentification requise");
        }
        if (role == null || !Set.of(roles).contains(role)) {
            throw new SwitchException(403, "FORBIDDEN", "Action non autorisée pour ce profil");
        }
    }
}
