package com.bankati.switching.persistence;

import java.time.Instant;
import java.util.UUID;

import com.bankati.switching.core.Types.JournalEntry;
import com.bankati.switching.core.Types.Status;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "journal_entries")
public class JournalRow {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "transaction_id")
    private UUID transactionId;
    private String step;
    @Enumerated(EnumType.STRING)
    private Status status;
    private String detail;
    @Column(name = "duration_ms")
    private long durationMs;
    @Column(name = "created_at")
    private Instant createdAt;

    protected JournalRow() {
    }

    static JournalRow from(JournalEntry e) {
        JournalRow r = new JournalRow();
        r.transactionId = e.transactionId();
        r.step = e.step();
        r.status = e.status();
        r.detail = e.detail();
        r.durationMs = e.durationMs();
        r.createdAt = e.at();
        return r;
    }

    public JournalEntry toDomain() {
        return new JournalEntry(transactionId, step, status, detail, durationMs, createdAt);
    }
}
