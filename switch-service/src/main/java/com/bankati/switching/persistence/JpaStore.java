package com.bankati.switching.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.bankati.switching.core.RefundOp;
import com.bankati.switching.core.Store;
import com.bankati.switching.core.SwitchTx;
import com.bankati.switching.core.Types.JournalEntry;
import com.bankati.switching.core.Types.Operation;
import com.bankati.switching.core.Types.RefundState;
import com.bankati.switching.core.Types.Status;

/** Transactions de base ouvertes explicitement (pas de @Transactional appelé depuis la même classe). */
@Component
public class JpaStore implements Store {

    private static final Logger log = LoggerFactory.getLogger(JpaStore.class);

    private final Repositories.Transactions transactions;
    private final Repositories.Refunds refunds;
    private final Repositories.Outbox outbox;
    private final Repositories.Journal journal;
    private final TransactionTemplate tx;

    public JpaStore(Repositories.Transactions transactions, Repositories.Refunds refunds, Repositories.Outbox outbox,
                    Repositories.Journal journal, PlatformTransactionManager manager) {
        this.transactions = transactions;
        this.refunds = refunds;
        this.outbox = outbox;
        this.journal = journal;
        this.tx = new TransactionTemplate(manager);
    }

    @Override
    public Optional<SwitchTx> find(UUID id) {
        return transactions.findById(id).map(TxEntity::toDomain);
    }

    @Override
    public boolean insert(SwitchTx value) {
        try {
            transactions.saveAndFlush(TxEntity.from(value));
            return true;
        } catch (DataIntegrityViolationException e) {
            if (transactions.existsById(value.transactionId)) {
                return false;
            }
            throw e; // autre contrainte violée : ce n'est pas un doublon
        }
    }

    @Override
    public <T> T locked(UUID id, Function<SwitchTx, T> action) {
        return tx.execute(status -> {
            TxEntity entity = transactions.lockById(id).orElseThrow();
            SwitchTx value = entity.toDomain();
            T result = action.apply(value);
            entity.copyFrom(value);
            return result;
        });
    }

    @Override
    public long countByCardSince(String cardHash, Instant since) {
        return transactions.countByCardHashAndCreatedAtGreaterThanEqual(cardHash, since);
    }

    @Override
    public boolean cardSeenInOtherCountry(String cardHash, String country, Instant since) {
        return transactions.countOtherCountry(cardHash, country, since) > 0;
    }

    @Override
    public Optional<RefundOp> findRefund(UUID refundId) {
        return refunds.findById(refundId).map(RefundEntity::toDomain);
    }

    @Override
    public List<RefundOp> refundsOf(UUID id) {
        return refunds.findByTransactionId(id).stream().map(RefundEntity::toDomain).toList();
    }

    @Override
    public void saveRefund(RefundOp refund) {
        tx.executeWithoutResult(status -> refunds.findById(refund.refundId).ifPresentOrElse(
                e -> e.copyFrom(refund), () -> refunds.save(RefundEntity.from(refund))));
    }

    @Override
    public void addOperation(Operation operation) {
        outbox.save(OperationEntity.from(operation));
    }

    @Override
    public void journal(JournalEntry e) {
        log.info("transactionId={} etape={} statut={} {} ({} ms)", e.transactionId(), e.step(), e.status(),
                e.detail(), e.durationMs());
        journal.save(JournalRow.from(e));
    }

    @Override
    public List<UUID> dueRetries(Instant now) {
        return transactions.dueRetries(now);
    }

    @Override
    public List<UUID> staleInFlight(Instant before) {
        return transactions.waiting(Status.EN_ATTENTE, false, before);
    }

    @Override
    public List<UUID> expiredOtpWaits(Instant before) {
        return transactions.waiting(Status.EN_ATTENTE, true, before);
    }

    @Override
    public List<RefundOp> pendingRefunds(Instant createdBefore) {
        return refunds.findByStateAndCreatedAtBefore(RefundState.PENDING, createdBefore).stream()
                .map(RefundEntity::toDomain).toList();
    }
}
