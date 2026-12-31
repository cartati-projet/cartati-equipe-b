package com.bankati.clearing.web;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import javax.crypto.SecretKey;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.bankati.clearing.core.BatchEntity;
import com.bankati.clearing.core.ClearingService;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

@RestController
@RequestMapping("/api/clearing/batches")
public class BatchController {

    public record Generate(@NotNull LocalDate date) {
    }

    private final ClearingService service;
    private final JwtParser parser;

    public BatchController(ClearingService service, @Value("${bankati.jwt.secret}") String secret) {
        this.service = service;
        SecretKey key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.parser = Jwts.parser().verifyWith(key).build();
    }

    @PostMapping
    public BatchEntity generate(@RequestHeader(value = "Authorization", required = false) String auth,
                                @Valid @RequestBody Generate body) {
        require(auth, "ADMIN");
        return service.generate(body.date());
    }

    @GetMapping
    public List<BatchEntity> list(@RequestHeader(value = "Authorization", required = false) String auth) {
        require(auth, "ADMIN", "AGENT");
        return service.list();
    }

    @GetMapping("/{id}")
    public BatchEntity get(@RequestHeader(value = "Authorization", required = false) String auth,
                           @PathVariable UUID id) {
        require(auth, "ADMIN", "AGENT");
        return find(id);
    }

    @GetMapping("/{id}/file")
    public ResponseEntity<String> file(@RequestHeader(value = "Authorization", required = false) String auth,
                                       @PathVariable UUID id) {
        require(auth, "ADMIN");
        return ResponseEntity.ok().contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(find(id).getContent());
    }

    private BatchEntity find(UUID id) {
        return service.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private void require(String authorization, String... roles) {
        String role = null;
        if (authorization != null && authorization.startsWith("Bearer ")) {
            try {
                role = parser.parseSignedClaims(authorization.substring(7).trim()).getPayload()
                        .get("role", String.class);
            } catch (JwtException | IllegalArgumentException e) {
                role = null;
            }
        }
        if (role == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        if (!Set.of(roles).contains(role)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }
}
