package com.bankati.switching.persistence;

import java.time.Instant;
import java.util.UUID;

import com.bankati.switching.core.WalletVault.State;
import com.bankati.switching.core.WalletVault.TokenRecord;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "wallet_tokens")
public class WalletTokenEntity {

    @Id
    private UUID id;
    @Column(name = "card_ref", nullable = false)
    private UUID cardRef;
    @Column(name = "token_hash", nullable = false)
    private String tokenHash;
    @Column(name = "pan_encrypted", nullable = false)
    private String panEncrypted;
    @Column(nullable = false)
    private String bin;
    @Column(nullable = false)
    private String last4;
    @Column(name = "expiry_month", nullable = false)
    private int expiryMonth;
    @Column(name = "expiry_year", nullable = false)
    private int expiryYear;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private State state;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    protected WalletTokenEntity() {
    }

    public static WalletTokenEntity of(TokenRecord r) {
        WalletTokenEntity e = new WalletTokenEntity();
        e.id = r.id();
        e.cardRef = r.cardRef();
        e.tokenHash = r.tokenHash();
        e.panEncrypted = r.panEncrypted();
        e.bin = r.bin();
        e.last4 = r.last4();
        e.expiryMonth = r.expiryMonth();
        e.expiryYear = r.expiryYear();
        e.state = r.state();
        e.createdAt = r.createdAt();
        e.expiresAt = r.expiresAt();
        return e;
    }

    public TokenRecord toRecord() {
        return new TokenRecord(id, cardRef, tokenHash, panEncrypted, bin, last4, expiryMonth, expiryYear, state,
                createdAt, expiresAt);
    }
}
