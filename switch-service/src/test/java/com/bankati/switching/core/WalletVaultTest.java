package com.bankati.switching.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.bankati.switching.core.WalletVault.State;
import com.bankati.switching.core.WalletVault.TokenRecord;
import com.bankati.switching.core.WalletVault.TokenStore;

class WalletVaultTest {

    static final class MovingClock extends Clock {
        Instant now = Instant.parse("2026-12-22T09:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    static final class MemoryStore implements TokenStore {
        final Map<String, TokenRecord> byHash = new HashMap<>();

        @Override
        public void save(TokenRecord r) {
            byHash.put(r.tokenHash(), r);
        }

        @Override
        public Optional<TokenRecord> findByHash(String hash) {
            return Optional.ofNullable(byHash.get(hash));
        }

        @Override
        public int revokeByCardRef(UUID cardRef) {
            int n = 0;
            for (Map.Entry<String, TokenRecord> e : byHash.entrySet()) {
                TokenRecord r = e.getValue();
                if (r.cardRef().equals(cardRef) && r.state() == State.ACTIVE) {
                    e.setValue(new TokenRecord(r.id(), r.cardRef(), r.tokenHash(), r.panEncrypted(), r.bin(), r.last4(),
                            r.expiryMonth(), r.expiryYear(), State.REVOKED, r.createdAt(), r.expiresAt()));
                    n++;
                }
            }
            return n;
        }
    }

    static final String PAN = "4000001234567893";
    final MovingClock clock = new MovingClock();
    final MemoryStore store = new MemoryStore();
    final WalletVault vault = new WalletVault(store, new byte[32], "cle-hmac-de-test-de-32-caracteres!!".getBytes(StandardCharsets.UTF_8),
            Duration.ofDays(30), clock);

    @Test
    void a_token_gives_back_the_card_without_any_cvv() {
        String token = vault.enroll(UUID.randomUUID(), PAN, 12, 2029);
        assertTrue(token.startsWith("wt_"));
        WalletVault.Card card = vault.resolve(token).orElseThrow();
        assertEquals(PAN, card.number());
        assertEquals(12, card.expiryMonth());
        assertEquals(2029, card.expiryYear());
        assertFalse(card.toString().contains(PAN), "le numéro complet ne doit pas apparaître dans toString()");
    }

    @Test
    void neither_the_token_nor_the_card_number_is_stored_in_clear() {
        String token = vault.enroll(UUID.randomUUID(), PAN, 12, 2029);
        for (TokenRecord r : store.byHash.values()) {
            assertNotEquals(token, r.tokenHash());
            assertFalse(r.tokenHash().contains(token));
            assertFalse(r.panEncrypted().contains(PAN));
            assertFalse(r.panEncrypted().contains("4000001234"));
        }
    }

    @Test
    void unknown_malformed_or_foreign_tokens_resolve_to_nothing() {
        vault.enroll(UUID.randomUUID(), PAN, 12, 2029);
        assertTrue(vault.resolve("wt_inconnu").isEmpty());
        assertTrue(vault.resolve("4000001234567893").isEmpty());
        assertTrue(vault.resolve(null).isEmpty());
        assertTrue(vault.resolve("wt_" + "a".repeat(500)).isEmpty());
    }

    @Test
    void a_new_token_for_the_same_card_revokes_the_previous_one() {
        UUID cardRef = UUID.randomUUID();
        String first = vault.enroll(cardRef, PAN, 12, 2029);
        String second = vault.enroll(cardRef, PAN, 12, 2029);
        assertNotEquals(first, second);
        assertTrue(vault.resolve(first).isEmpty());
        assertTrue(vault.resolve(second).isPresent());
    }

    @Test
    void revoking_a_card_kills_its_tokens_but_not_those_of_other_cards() {
        UUID mine = UUID.randomUUID();
        String token = vault.enroll(mine, PAN, 12, 2029);
        String other = vault.enroll(UUID.randomUUID(), "4000009999999991", 1, 2030);
        vault.revoke(mine);
        assertTrue(vault.resolve(token).isEmpty());
        assertTrue(vault.resolve(other).isPresent());
        vault.revoke(mine); // rejouable
    }

    @Test
    void a_token_expires() {
        String token = vault.enroll(UUID.randomUUID(), PAN, 12, 2029);
        clock.now = clock.now.plus(Duration.ofDays(31));
        assertTrue(vault.resolve(token).isEmpty());
    }

    @Test
    void a_bad_card_number_or_key_is_refused() {
        assertThrows(SwitchException.class, () -> vault.enroll(UUID.randomUUID(), "1234", 12, 2029));
        assertThrows(IllegalArgumentException.class, () -> new WalletVault(store, new byte[16],
                "cle".getBytes(StandardCharsets.UTF_8), Duration.ofDays(1), clock));
    }
}
