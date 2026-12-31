package com.bankati.switching.web;

import java.time.Instant;
import java.util.UUID;

import com.bankati.switching.core.Types.Channel;

import com.fasterxml.jackson.annotation.JsonIgnore;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Corps des requêtes. Les types sensibles masquent leur toString(). */
public final class Requests {

    private Requests() {
    }

    public record Authorization(@NotNull UUID transactionId, @NotNull UUID merchantId,
                                @Pattern(regexp = "^[A-Z]{2}$") String merchantCountry,
                                @NotNull @Min(1) Long amountCents,
                                @NotNull @Pattern(regexp = "^[A-Z]{3}$") String currency,
                                @NotNull Channel channel, @Valid Card card,
                                @Pattern(regexp = "^wt_[A-Za-z0-9_-]{20,90}$") String walletToken,
                                @NotNull Instant requestedAt) {

        /** Une carte, ou un jeton de portefeuille (canal WALLET seulement), jamais les deux ni aucun. */
        @JsonIgnore
        @AssertTrue(message = "Fournir soit card, soit walletToken (canal WALLET uniquement), pas les deux")
        public boolean isCardOrToken() {
            boolean token = walletToken != null;
            return token ? card == null && channel == Channel.WALLET : card != null;
        }

        @Override
        public String toString() {
            return "Authorization[transactionId=" + transactionId + "]";
        }
    }

    /** Création d'un jeton de portefeuille par l'émetteur. Le numéro ne doit jamais être journalisé. */
    public record WalletEnrollment(@NotNull UUID cardRef,
                                   @NotNull @Pattern(regexp = "^[0-9]{16}$") String number,
                                   @NotNull @Min(1) @Max(12) Integer expiryMonth,
                                   @NotNull @Min(2000) @Max(2099) Integer expiryYear) {
        @Override
        public String toString() {
            return "WalletEnrollment[cardRef=" + cardRef + "]";
        }
    }

    public record Card(@NotNull @Pattern(regexp = "^[0-9]{16}$") String number,
                       @NotNull @Min(1) @Max(12) Integer expiryMonth,
                       @NotNull @Min(2000) @Max(2099) Integer expiryYear,
                       @Pattern(regexp = "^[0-9]{3}$") String cvv) {
        @Override
        public String toString() {
            return "Card[***]";
        }
    }

    public record Otp(@NotNull @Pattern(regexp = "^[0-9]{6}$") String otp) {
        @Override
        public String toString() {
            return "Otp[***]";
        }
    }

    public record Capture(@NotNull @Min(1) Long amountCents) {
    }

    public record Cancellation(@NotNull @Pattern(regexp = "MERCHANT_REQUEST|CUSTOMER_REQUEST|TIMEOUT_NO_RESPONSE")
                               String reason) {
    }

    public record Refund(@NotNull UUID refundId, @NotNull UUID transactionId, @NotNull @Min(1) Long amountCents) {
    }

    public record Fault(@NotNull com.bankati.switching.core.FaultInjector.Mode mode, @Min(0) @Max(30000) long delayMs) {
    }
}
