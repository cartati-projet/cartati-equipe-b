package com.bankati.switching.core;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import com.bankati.switching.core.Types.JournalEntry;
import com.bankati.switching.core.Types.Operation;

/** Persistance. L'implémentation JPA est dans le package persistence ; les tests en utilisent une en mémoire. */
public interface Store {

    Optional<SwitchTx> find(UUID transactionId);

    /** false si l'identifiant existe déjà : c'est la base (clé primaire) qui tranche entre deux demandes. */
    boolean insert(SwitchTx tx);

    /**
     * Exécute l'action avec la transaction verrouillée et enregistre ses modifications, le tout de façon atomique
     * (avec les remboursements et les opérations écrits pendant l'action).
     */
    <T> T locked(UUID transactionId, Function<SwitchTx, T> action);

    long countByCardSince(String cardHash, Instant since);

    boolean cardSeenInOtherCountry(String cardHash, String country, Instant since);

    Optional<RefundOp> findRefund(UUID refundId);

    List<RefundOp> refundsOf(UUID transactionId);

    void saveRefund(RefundOp refund);

    /** À n'appeler que dans locked() : écrit dans la boîte d'envoi (outbox), publiée ensuite vers RabbitMQ. */
    void addOperation(Operation operation);

    void journal(JournalEntry entry);

    /** Identifiants à reprendre : annulation ou capture en attente et échue. */
    List<UUID> dueRetries(Instant now);

    /** Transactions EN_ATTENTE sans OTP et non mises à jour depuis « before » (service arrêté en plein appel). */
    List<UUID> staleInFlight(Instant before);

    List<UUID> expiredOtpWaits(Instant before);

    List<RefundOp> pendingRefunds(Instant createdBefore);
}
