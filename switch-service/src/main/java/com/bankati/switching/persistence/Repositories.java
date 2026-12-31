package com.bankati.switching.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.bankati.switching.core.Types.RefundState;
import com.bankati.switching.core.Types.Status;

import jakarta.persistence.LockModeType;

public final class Repositories {

    private Repositories() {
    }

    public interface Transactions extends JpaRepository<TxEntity, UUID> {

        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("select t from TxEntity t where t.transactionId = :id")
        Optional<TxEntity> lockById(@Param("id") UUID id);

        long countByCardHashAndCreatedAtGreaterThanEqual(String cardHash, Instant since);

        @Query("select count(t) from TxEntity t where t.cardHash = :hash and t.createdAt >= :since "
                + "and t.merchantCountry is not null and t.merchantCountry <> :country")
        long countOtherCountry(@Param("hash") String hash, @Param("country") String country,
                               @Param("since") Instant since);

        @Query("select t.transactionId from TxEntity t where (t.reversalPending = true or t.capturePending = true) "
                + "and t.nextAttemptAt <= :now")
        List<UUID> dueRetries(@Param("now") Instant now);

        @Query("select t.transactionId from TxEntity t where t.status = :status and t.otpRequired = :otp "
                + "and t.updatedAt < :before")
        List<UUID> waiting(@Param("status") Status status, @Param("otp") boolean otp, @Param("before") Instant before);

        @Query("select t from TxEntity t where t.createdAt >= :from and t.createdAt < :to order by t.createdAt")
        List<TxEntity> createdBetween(@Param("from") Instant from, @Param("to") Instant to);
    }

    public interface WalletTokens extends JpaRepository<WalletTokenEntity, UUID> {

        Optional<WalletTokenEntity> findByTokenHash(String tokenHash);

        @org.springframework.data.jpa.repository.Modifying
        @Query("update WalletTokenEntity w set w.state = :revoked where w.cardRef = :cardRef and w.state = :active")
        int revoke(@Param("cardRef") UUID cardRef, @Param("revoked") com.bankati.switching.core.WalletVault.State revoked,
                   @Param("active") com.bankati.switching.core.WalletVault.State active);

        default int revokeActive(UUID cardRef) {
            return revoke(cardRef, com.bankati.switching.core.WalletVault.State.REVOKED,
                    com.bankati.switching.core.WalletVault.State.ACTIVE);
        }
    }

    public interface Refunds extends JpaRepository<RefundEntity, UUID> {

        List<RefundEntity> findByTransactionId(UUID transactionId);

        List<RefundEntity> findByStateAndCreatedAtBefore(RefundState state, Instant before);
    }

    public interface Outbox extends JpaRepository<OperationEntity, Long> {

        List<OperationEntity> findTop100ByPublishedAtIsNullOrderById();

        List<OperationEntity> findByOccurredAtGreaterThanEqualAndOccurredAtLessThanOrderById(Instant from, Instant to);
    }

    public interface Journal extends JpaRepository<JournalRow, Long> {

        List<JournalRow> findByTransactionIdOrderById(UUID transactionId);
    }

    public interface BinRoutes extends JpaRepository<BinRoute, String> {
    }
}
