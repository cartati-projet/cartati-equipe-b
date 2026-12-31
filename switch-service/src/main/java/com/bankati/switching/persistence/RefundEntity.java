package com.bankati.switching.persistence;

import org.springframework.data.domain.Persistable;

import com.bankati.switching.core.Types.RefundState;
import java.time.Instant;
import java.util.UUID;
import com.bankati.switching.core.RefundOp;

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
@Table(name = "switch_refunds")
public class RefundEntity implements Persistable<UUID> {

    @Id
    @Column(name = "refund_id")
    private UUID refundId;

    @Column(name = "transaction_id")
    private UUID transactionId;

    @Column(name = "amount_cents")
    private long amountCents;

    @Enumerated(EnumType.STRING)
    @Column(name = "state")
    private RefundState state;

    @Column(name = "created_at")
    private Instant createdAt;

    /** Identifiant fourni par l'appelant : sans ceci, Spring Data ferait un UPDATE au lieu d'un INSERT. */
    @Transient
    private boolean isNew = true;

    protected RefundEntity() {
    }

    static RefundEntity from(RefundOp d) {
        RefundEntity e = new RefundEntity();
        e.copyFrom(d);
        return e;
    }

    void copyFrom(RefundOp d) {
        this.refundId = d.refundId;
        this.transactionId = d.transactionId;
        this.amountCents = d.amountCents;
        this.state = d.state;
        this.createdAt = d.createdAt;
    }

    public RefundOp toDomain() {
        RefundOp d = new RefundOp();
        d.refundId = this.refundId;
        d.transactionId = this.transactionId;
        d.amountCents = this.amountCents;
        d.state = this.state;
        d.createdAt = this.createdAt;
        return d;
    }

    @Override
    public UUID getId() {
        return refundId;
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
