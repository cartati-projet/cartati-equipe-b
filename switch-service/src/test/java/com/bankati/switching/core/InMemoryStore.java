package com.bankati.switching.core;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import com.bankati.switching.core.Types.JournalEntry;
import com.bankati.switching.core.Types.Operation;
import com.bankati.switching.core.Types.RefundState;
import com.bankati.switching.core.Types.Status;

/** Base en mémoire avec le même contrat que la base réelle : copies à la lecture, annulation si exception. */
class InMemoryStore implements Store {

    final Map<UUID, SwitchTx> txs = new LinkedHashMap<>();
    final Map<UUID, RefundOp> refunds = new LinkedHashMap<>();
    final List<Operation> operations = new ArrayList<>();
    final List<JournalEntry> journal = new ArrayList<>();

    @Override
    public synchronized Optional<SwitchTx> find(UUID id) {
        return Optional.ofNullable(txs.get(id)).map(SwitchTx::copy);
    }

    @Override
    public synchronized boolean insert(SwitchTx tx) {
        return txs.putIfAbsent(tx.transactionId, tx.copy()) == null;
    }

    @Override
    public synchronized <T> T locked(UUID id, Function<SwitchTx, T> action) {
        SwitchTx work = txs.get(id).copy();
        Map<UUID, RefundOp> refundsBefore = new LinkedHashMap<>(refunds);
        int operationsBefore = operations.size();
        try {
            T result = action.apply(work);
            txs.put(id, work);
            return result;
        } catch (RuntimeException e) {
            refunds.clear();
            refunds.putAll(refundsBefore);
            while (operations.size() > operationsBefore) {
                operations.remove(operations.size() - 1);
            }
            throw e;
        }
    }

    @Override
    public synchronized long countByCardSince(String cardHash, Instant since) {
        return txs.values().stream().filter(t -> cardHash.equals(t.cardHash) && !t.createdAt.isBefore(since)).count();
    }

    @Override
    public synchronized boolean cardSeenInOtherCountry(String cardHash, String country, Instant since) {
        return txs.values().stream().anyMatch(t -> cardHash.equals(t.cardHash) && !t.createdAt.isBefore(since)
                && t.merchantCountry != null && !t.merchantCountry.equals(country));
    }

    @Override
    public synchronized Optional<RefundOp> findRefund(UUID refundId) {
        return Optional.ofNullable(refunds.get(refundId)).map(RefundOp::copy);
    }

    @Override
    public synchronized List<RefundOp> refundsOf(UUID id) {
        return refunds.values().stream().filter(r -> r.transactionId.equals(id)).map(RefundOp::copy).toList();
    }

    @Override
    public synchronized void saveRefund(RefundOp refund) {
        refunds.put(refund.refundId, refund.copy());
    }

    @Override
    public synchronized void addOperation(Operation operation) {
        operations.add(operation);
    }

    @Override
    public synchronized void journal(JournalEntry entry) {
        journal.add(entry);
    }

    @Override
    public synchronized List<UUID> dueRetries(Instant now) {
        return txs.values().stream()
                .filter(t -> (t.reversalPending || t.capturePending) && !t.nextAttemptAt.isAfter(now))
                .map(t -> t.transactionId).toList();
    }

    @Override
    public synchronized List<UUID> staleInFlight(Instant before) {
        return txs.values().stream().filter(t -> t.inFlight() && t.updatedAt.isBefore(before))
                .map(t -> t.transactionId).toList();
    }

    @Override
    public synchronized List<UUID> expiredOtpWaits(Instant before) {
        return txs.values().stream()
                .filter(t -> t.status == Status.EN_ATTENTE && t.otpRequired && t.updatedAt.isBefore(before))
                .map(t -> t.transactionId).toList();
    }

    @Override
    public synchronized List<RefundOp> pendingRefunds(Instant createdBefore) {
        return refunds.values().stream()
                .filter(r -> r.state == RefundState.PENDING && r.createdAt.isBefore(createdBefore))
                .map(RefundOp::copy).toList();
    }
}
