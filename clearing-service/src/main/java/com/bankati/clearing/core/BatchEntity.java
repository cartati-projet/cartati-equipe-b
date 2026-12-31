package com.bankati.clearing.core;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnore;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Un lot envoyé ou à envoyer. Le contenu est gardé en base : un renvoi est identique au premier envoi. */
@Entity
@Table(name = "clearing_batches")
public class BatchEntity {

    public enum Status { CREATED, SENT, FAILED }

    @Id
    @Column(name = "batch_id")
    private UUID batchId;
    @Column(name = "business_date")
    private LocalDate businessDate;
    @Column(name = "item_count")
    private int itemCount;
    @Column(name = "capture_total_cents")
    private long captureTotalCents;
    @Column(name = "refund_total_cents")
    private long refundTotalCents;
    private String sha256;
    private String content;
    @Enumerated(EnumType.STRING)
    private Status status;
    @Column(name = "generated_at")
    private Instant generatedAt;
    @Column(name = "sent_at")
    private Instant sentAt;
    private int attempts;
    @Column(name = "last_error")
    private String lastError;

    protected BatchEntity() {
    }

    static BatchEntity create(LocalDate date, ClearingFile file, Instant now) {
        BatchEntity b = new BatchEntity();
        b.batchId = UUID.randomUUID();
        b.businessDate = date;
        b.itemCount = file.itemCount();
        b.captureTotalCents = file.captureTotalCents();
        b.refundTotalCents = file.refundTotalCents();
        b.sha256 = file.sha256();
        b.content = new String(file.content(), java.nio.charset.StandardCharsets.UTF_8);
        b.status = Status.CREATED;
        b.generatedAt = now;
        return b;
    }

    void sent(Instant at) {
        status = Status.SENT;
        sentAt = at;
        attempts++;
        lastError = null;
    }

    void failed(String error) {
        status = Status.FAILED;
        attempts++;
        lastError = error;
    }

    public ClearingFile file() {
        return new ClearingFile(content.getBytes(java.nio.charset.StandardCharsets.UTF_8), sha256, itemCount,
                captureTotalCents, refundTotalCents);
    }

    public UUID getBatchId() { return batchId; }
    public LocalDate getBusinessDate() { return businessDate; }
    public int getItemCount() { return itemCount; }
    public long getCaptureTotalCents() { return captureTotalCents; }
    public long getRefundTotalCents() { return refundTotalCents; }
    public String getSha256() { return sha256; }
    public Status getStatus() { return status; }
    public Instant getGeneratedAt() { return generatedAt; }
    public Instant getSentAt() { return sentAt; }
    public int getAttempts() { return attempts; }
    public String getLastError() { return lastError; }

    @JsonIgnore
    public String getContent() { return content; }
}
