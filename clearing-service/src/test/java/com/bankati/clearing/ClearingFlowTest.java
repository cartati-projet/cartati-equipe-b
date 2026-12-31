package com.bankati.clearing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import com.bankati.clearing.core.BatchEntity;
import com.bankati.clearing.core.ClearingFile;
import com.bankati.clearing.core.ClearingService;

/** Base H2 et services distants injoignables : le lot est gardé FAILED, jamais perdu ni dupliqué. */
@SpringBootTest
@ActiveProfiles("test")
class ClearingFlowTest {

    @Autowired
    ClearingService service;

    @Test
    void duplicateEventAndUnreachableReconciliation() {
        ClearingFile.Item item = new ClearingFile.Item(UUID.randomUUID(), UUID.randomUUID(), ClearingFile.Type.CAPTURE,
                "AUTH01", 1000, "MAD", "400000******0002", UUID.randomUUID(), Instant.parse("2026-12-22T09:00:00Z"));
        service.record(item);
        service.record(item);
        BatchEntity first = service.generate(LocalDate.parse("2026-12-22"));
        BatchEntity second = service.generate(LocalDate.parse("2026-12-22"));
        assertEquals(1, first.getItemCount());
        assertEquals(first.getBatchId(), second.getBatchId());
        assertEquals(BatchEntity.Status.FAILED, second.getStatus());
    }
}
