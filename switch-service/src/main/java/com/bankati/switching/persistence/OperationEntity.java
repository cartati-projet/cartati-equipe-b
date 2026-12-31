package com.bankati.switching.persistence;

import java.time.Instant;
import java.util.UUID;

import com.bankati.switching.core.Types.Operation;
import com.bankati.switching.core.Types.OperationType;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Outbox : écrite dans la même transaction que le changement d'état, publiée ensuite vers RabbitMQ. */
@Entity
@Table(name = "outbox")
public class OperationEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "operation_id")
    private UUID operationId;
    @Column(name = "transaction_id")
    private UUID transactionId;
    @Enumerated(EnumType.STRING)
    private OperationType type;
    @Column(name = "authorization_code")
    private String authorizationCode;
    @Column(name = "amount_cents")
    private long amountCents;
    private String currency;
    @Column(name = "card_masked")
    private String cardMasked;
    @Column(name = "merchant_id")
    private UUID merchantId;
    @Column(name = "occurred_at")
    private Instant occurredAt;
    @Column(name = "published_at")
    private Instant publishedAt;

    protected OperationEntity() {
    }

    static OperationEntity from(Operation o) {
        OperationEntity e = new OperationEntity();
        e.operationId = o.operationId();
        e.transactionId = o.transactionId();
        e.type = o.type();
        e.authorizationCode = o.authorizationCode();
        e.amountCents = o.amountCents();
        e.currency = o.currency();
        e.cardMasked = o.cardMasked();
        e.merchantId = o.merchantId();
        e.occurredAt = o.occurredAt();
        return e;
    }

    public Operation toDomain() {
        return new Operation(operationId, transactionId, type, authorizationCode, amountCents, currency, cardMasked,
                merchantId, occurredAt);
    }

    public void published(Instant at) {
        this.publishedAt = at;
    }
}
