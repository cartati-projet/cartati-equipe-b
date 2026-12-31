package com.bankati.clearing.core;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "clearing_items")
public class ItemEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "operation_id")
    private UUID operationId;
    @Column(name = "transaction_id")
    private UUID transactionId;
    @Enumerated(EnumType.STRING)
    private ClearingFile.Type type;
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
    @Column(name = "business_date")
    private LocalDate businessDate;

    protected ItemEntity() {
    }

    static ItemEntity from(ClearingFile.Item i) {
        ItemEntity e = new ItemEntity();
        e.operationId = i.operationId();
        e.transactionId = i.transactionId();
        e.type = i.type();
        e.authorizationCode = i.authorizationCode();
        e.amountCents = i.amountCents();
        e.currency = i.currency();
        e.cardMasked = i.cardMasked();
        e.merchantId = i.merchantId();
        e.occurredAt = i.occurredAt();
        e.businessDate = i.businessDate();
        return e;
    }

    ClearingFile.Item toItem() {
        return new ClearingFile.Item(operationId, transactionId, type, authorizationCode, amountCents, currency,
                cardMasked, merchantId, occurredAt);
    }
}
