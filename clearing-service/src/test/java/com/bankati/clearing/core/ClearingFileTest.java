package com.bankati.clearing.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class ClearingFileTest {

    static ClearingFile.Item item(ClearingFile.Type type, long amount, String card) {
        return new ClearingFile.Item(UUID.randomUUID(), UUID.randomUUID(), type, "AUTH01", amount, "MAD", card,
                UUID.randomUUID(), Instant.parse("2026-12-22T23:59:59.900Z"));
    }

    @Test
    void totalsAndStableChecksum() {
        ClearingFile.Item a = item(ClearingFile.Type.CAPTURE, 1000, "400000******0002");
        ClearingFile.Item b = item(ClearingFile.Type.REFUND, 250, "400000******0002");
        ClearingFile file = ClearingFile.of(List.of(a, b));
        assertEquals(2, file.itemCount());
        assertEquals(1000L, file.captureTotalCents());
        assertEquals(250L, file.refundTotalCents());
        assertEquals(file.sha256(), ClearingFile.of(List.of(b, a)).sha256());
        assertTrue(new String(file.content()).startsWith(ClearingFile.HEADER + "\n"));
        assertEquals("2026-12-22", a.businessDate().toString());
    }

    @Test
    void fullCardNumberIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> item(ClearingFile.Type.CAPTURE, 1000, "4000000000000002"));
    }
}
