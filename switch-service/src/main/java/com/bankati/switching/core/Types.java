package com.bankati.switching.core;

import java.time.Instant;
import java.util.UUID;

/** Types du domaine, sans aucune dépendance à Spring : ils se testent avec du Java seul. */
public final class Types {

    private Types() {
    }

    public enum Status { EN_ATTENTE, AUTORISEE, REFUSEE, ANNULEE, CAPTUREE, REMBOURSEE }

    public enum Decline {
        SOLDE_INSUFFISANT, CARTE_BLOQUEE, CARTE_EXPIREE, PLAFOND_DEPASSE, OTP_INVALIDE, SUSPICION_FRAUDE,
        BANQUE_INDISPONIBLE
    }

    public enum Channel { ONLINE, TERMINAL, WALLET }

    public enum RefundState { PENDING, DONE, FAILED }

    public enum OperationType { CAPTURE, REFUND }

    /** Demande de l'acquéreur. toString() masque le numéro et le CVV. */
    public record AuthCommand(UUID transactionId, UUID merchantId, String merchantCountry, long amountCents,
                              String currency, Channel channel, String cardNumber, int expiryMonth, int expiryYear,
                              String cvv, Instant requestedAt) {

        public String bin() {
            return cardNumber.substring(0, 6);
        }

        public String maskedCard() {
            return bin() + "******" + cardNumber.substring(cardNumber.length() - 4);
        }

        @Override
        public String toString() {
            return "AuthCommand[transactionId=" + transactionId + ", card=" + maskedCard() + "]";
        }
    }

    /** Ce que répond le switch (même forme que l'émetteur). */
    public record AuthResult(UUID transactionId, Status status, Decline declineCode, boolean otpRequired,
                             String authorizationCode, Instant processedAt) {
    }

    /** Une capture ou un remboursement à compenser le soir. */
    public record Operation(UUID operationId, UUID transactionId, OperationType type, String authorizationCode,
                            long amountCents, String currency, String cardMasked, UUID merchantId,
                            Instant occurredAt) {
    }

    public record JournalEntry(UUID transactionId, String step, Status status, String detail, long durationMs,
                               Instant at) {
    }
}
