package com.bankati.clearing.core;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/** Le fichier de compensation du contrat clearing-reconciliation : 9 colonnes, UTF-8, montants en centimes. */
public record ClearingFile(byte[] content, String sha256, int itemCount, long captureTotalCents,
                           long refundTotalCents) {

    public static final String HEADER = "transactionId,authorizationCode,type,amountCents,currency,cardMasked,"
            + "merchantId,status,occurredAt";

    private static final Pattern MASKED = Pattern.compile("^[0-9]{6}\\*{6}[0-9]{4}$");

    public enum Type { CAPTURE, REFUND }

    public record Item(UUID operationId, UUID transactionId, Type type, String authorizationCode, long amountCents,
                       String currency, String cardMasked, UUID merchantId, Instant occurredAt) {

        public Item {
            if (cardMasked == null || !MASKED.matcher(cardMasked).matches()) {
                // La valeur n'est pas répétée : ce pourrait être un numéro complet.
                throw new IllegalArgumentException("cardMasked : format masqué obligatoire");
            }
            if (amountCents <= 0) {
                throw new IllegalArgumentException("amountCents doit être positif");
            }
        }

        public LocalDate businessDate() {
            return LocalDate.ofInstant(occurredAt, java.time.ZoneOffset.UTC);
        }
    }

    /** L'ordre est fixé : les mêmes opérations donnent toujours la même empreinte. */
    public static ClearingFile of(List<Item> items) {
        StringBuilder csv = new StringBuilder(HEADER).append('\n');
        long captures = 0;
        long refunds = 0;
        List<Item> sorted = items.stream()
                .sorted(Comparator.comparing(Item::occurredAt).thenComparing(i -> i.operationId().toString()))
                .toList();
        for (Item i : sorted) {
            boolean capture = i.type() == Type.CAPTURE;
            captures += capture ? i.amountCents() : 0;
            refunds += capture ? 0 : i.amountCents();
            csv.append(String.join(",", i.transactionId().toString(),
                    i.authorizationCode() == null ? "" : i.authorizationCode(), i.type().name(),
                    Long.toString(i.amountCents()), i.currency(), i.cardMasked(), i.merchantId().toString(),
                    capture ? "CAPTUREE" : "REMBOURSEE",
                    i.occurredAt().truncatedTo(ChronoUnit.SECONDS).toString())).append('\n');
        }
        byte[] bytes = csv.toString().getBytes(StandardCharsets.UTF_8);
        try {
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            return new ClearingFile(bytes, hash, sorted.size(), captures, refunds);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public String metadataJson(UUID batchId, LocalDate businessDate, Instant generatedAt) {
        return "{\"batchId\":\"" + batchId + "\",\"businessDate\":\"" + businessDate + "\",\"itemCount\":" + itemCount
                + ",\"captureTotalCents\":" + captureTotalCents + ",\"refundTotalCents\":" + refundTotalCents
                + ",\"sha256\":\"" + sha256 + "\",\"generatedAt\":\"" + generatedAt + "\"}";
    }
}
