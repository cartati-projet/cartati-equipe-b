package com.bankati.switching.core;

import java.time.Instant;
import java.util.UUID;

import com.bankati.switching.core.Types.Channel;
import com.bankati.switching.core.Types.Decline;
import com.bankati.switching.core.Types.Status;

/** État d'une transaction dans le switch. Ne contient ni numéro complet, ni CVV, ni OTP. */
public class SwitchTx {
    public UUID transactionId;
    public String fingerprint;
    public UUID merchantId;
    public String merchantCountry;
    public long amountCents;
    public String currency;
    public Channel channel;
    public String cardMasked;
    public String cardHash;
    public String issuerUrl;
    public Status status;
    public Decline declineCode;
    public boolean otpRequired;
    public String authorizationCode;
    public boolean reversalPending;
    public String reversalReason;
    public boolean capturePending;
    public int attempts;
    public Instant nextAttemptAt;
    public Instant createdAt;
    public Instant updatedAt;

    /** Demande envoyée à l'émetteur, réponse pas encore connue. */
    public boolean inFlight() {
        return status == Status.EN_ATTENTE && !otpRequired;
    }

    public SwitchTx copy() {
        SwitchTx c = new SwitchTx();
        c.transactionId = transactionId;
        c.fingerprint = fingerprint;
        c.merchantId = merchantId;
        c.merchantCountry = merchantCountry;
        c.amountCents = amountCents;
        c.currency = currency;
        c.channel = channel;
        c.cardMasked = cardMasked;
        c.cardHash = cardHash;
        c.issuerUrl = issuerUrl;
        c.status = status;
        c.declineCode = declineCode;
        c.otpRequired = otpRequired;
        c.authorizationCode = authorizationCode;
        c.reversalPending = reversalPending;
        c.reversalReason = reversalReason;
        c.capturePending = capturePending;
        c.attempts = attempts;
        c.nextAttemptAt = nextAttemptAt;
        c.createdAt = createdAt;
        c.updatedAt = updatedAt;
        return c;
    }
}
