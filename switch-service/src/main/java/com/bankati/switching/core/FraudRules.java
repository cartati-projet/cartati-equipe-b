package com.bankati.switching.core;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/** Règles anti-fraude simples du cahier des charges : fréquence, montant, pays. */
public record FraudRules(int maxPerWindow, Duration window, long maxAmountCents, Duration countryWindow) {

    /** Appelée après l'enregistrement de la demande : le compte inclut donc la demande en cours. */
    public Optional<String> check(Store store, String cardHash, String country, long amountCents, Instant now) {
        if (amountCents > maxAmountCents) {
            return Optional.of("MONTANT_INHABITUEL");
        }
        if (store.countByCardSince(cardHash, now.minus(window)) > maxPerWindow) {
            return Optional.of("FREQUENCE_ANORMALE");
        }
        if (country != null && store.cardSeenInOtherCountry(cardHash, country, now.minus(countryWindow))) {
            return Optional.of("PAYS_INCOHERENT");
        }
        return Optional.empty();
    }
}
