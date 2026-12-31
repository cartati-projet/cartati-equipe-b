package com.bankati.switching.core;

import java.time.Instant;
import java.util.UUID;

import com.bankati.switching.core.Types.RefundState;

public class RefundOp {
    public UUID refundId;
    public UUID transactionId;
    public long amountCents;
    public RefundState state;
    public Instant createdAt;

    public RefundOp copy() {
        RefundOp c = new RefundOp();
        c.refundId = refundId;
        c.transactionId = transactionId;
        c.amountCents = amountCents;
        c.state = state;
        c.createdAt = createdAt;
        return c;
    }
}
