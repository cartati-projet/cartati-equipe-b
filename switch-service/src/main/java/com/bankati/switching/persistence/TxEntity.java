package com.bankati.switching.persistence;

import org.springframework.data.domain.Persistable;

import com.bankati.switching.core.Types.Channel;
import com.bankati.switching.core.Types.Decline;
import com.bankati.switching.core.Types.Status;
import java.time.Instant;
import java.util.UUID;
import com.bankati.switching.core.SwitchTx;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

@Entity
@Table(name = "switch_transactions")
public class TxEntity implements Persistable<UUID> {

    @Id
    @Column(name = "transaction_id")
    private UUID transactionId;

    @Column(name = "fingerprint")
    private String fingerprint;

    @Column(name = "merchant_id")
    private UUID merchantId;

    @Column(name = "merchant_country")
    private String merchantCountry;

    @Column(name = "amount_cents")
    private long amountCents;

    @Column(name = "currency")
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel")
    private Channel channel;

    @Column(name = "card_masked")
    private String cardMasked;

    @Column(name = "card_hash")
    private String cardHash;

    @Column(name = "issuer_url")
    private String issuerUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "status")
    private Status status;

    @Enumerated(EnumType.STRING)
    @Column(name = "decline_code")
    private Decline declineCode;

    @Column(name = "otp_required")
    private boolean otpRequired;

    @Column(name = "authorization_code")
    private String authorizationCode;

    @Column(name = "reversal_pending")
    private boolean reversalPending;

    @Column(name = "reversal_reason")
    private String reversalReason;

    @Column(name = "capture_pending")
    private boolean capturePending;

    @Column(name = "attempts")
    private int attempts;

    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    /** Identifiant fourni par l'appelant : sans ceci, Spring Data ferait un UPDATE au lieu d'un INSERT. */
    @Transient
    private boolean isNew = true;

    protected TxEntity() {
    }

    static TxEntity from(SwitchTx d) {
        TxEntity e = new TxEntity();
        e.copyFrom(d);
        return e;
    }

    void copyFrom(SwitchTx d) {
        this.transactionId = d.transactionId;
        this.fingerprint = d.fingerprint;
        this.merchantId = d.merchantId;
        this.merchantCountry = d.merchantCountry;
        this.amountCents = d.amountCents;
        this.currency = d.currency;
        this.channel = d.channel;
        this.cardMasked = d.cardMasked;
        this.cardHash = d.cardHash;
        this.issuerUrl = d.issuerUrl;
        this.status = d.status;
        this.declineCode = d.declineCode;
        this.otpRequired = d.otpRequired;
        this.authorizationCode = d.authorizationCode;
        this.reversalPending = d.reversalPending;
        this.reversalReason = d.reversalReason;
        this.capturePending = d.capturePending;
        this.attempts = d.attempts;
        this.nextAttemptAt = d.nextAttemptAt;
        this.createdAt = d.createdAt;
        this.updatedAt = d.updatedAt;
    }

    public SwitchTx toDomain() {
        SwitchTx d = new SwitchTx();
        d.transactionId = this.transactionId;
        d.fingerprint = this.fingerprint;
        d.merchantId = this.merchantId;
        d.merchantCountry = this.merchantCountry;
        d.amountCents = this.amountCents;
        d.currency = this.currency;
        d.channel = this.channel;
        d.cardMasked = this.cardMasked;
        d.cardHash = this.cardHash;
        d.issuerUrl = this.issuerUrl;
        d.status = this.status;
        d.declineCode = this.declineCode;
        d.otpRequired = this.otpRequired;
        d.authorizationCode = this.authorizationCode;
        d.reversalPending = this.reversalPending;
        d.reversalReason = this.reversalReason;
        d.capturePending = this.capturePending;
        d.attempts = this.attempts;
        d.nextAttemptAt = this.nextAttemptAt;
        d.createdAt = this.createdAt;
        d.updatedAt = this.updatedAt;
        return d;
    }

    @Override
    public UUID getId() {
        return transactionId;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    @PostLoad
    @PostPersist
    void markPersisted() {
        isNew = false;
    }
}
