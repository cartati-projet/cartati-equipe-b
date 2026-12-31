package com.bankati.clearing.core;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public final class Repositories {

    private Repositories() {
    }

    public interface Items extends JpaRepository<ItemEntity, Long> {

        List<ItemEntity> findByBusinessDate(LocalDate businessDate);

        boolean existsByOperationIdAndType(UUID operationId, ClearingFile.Type type);
    }

    public interface Batches extends JpaRepository<BatchEntity, UUID> {

        Optional<BatchEntity> findFirstByBusinessDateOrderByGeneratedAtDesc(LocalDate businessDate);

        List<BatchEntity> findByStatusNotAndAttemptsLessThan(BatchEntity.Status status, int maxAttempts);

        List<BatchEntity> findAllByOrderByGeneratedAtDesc();
    }
}
