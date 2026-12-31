package com.bankati.switching.core;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Coffre des jetons de portefeuille (tokenisation). Java pur, sans Spring.
 *
 * <p>Le jeton remplace le numéro de carte et le CVV dans le QR code du téléphone. Seul ce coffre sait retrouver la carte
 * derrière un jeton. Ce qu'il garde :</p>
 * <ul>
 *   <li>le numéro, chiffré (AES-256-GCM) ;</li>
 *   <li>pas le jeton lui-même, seulement son empreinte HMAC : une fuite de la base ne permet pas de payer ;</li>
 *   <li>jamais le CVV.</li>
 * </ul>
 * <p>Un jeton vit jusqu'à son expiration ou jusqu'à ce que l'émetteur le révoque (retrait de la carte du portefeuille).
 * Simplification assumée : le jeton est réutilisable (un vrai réseau ajoute un cryptogramme à usage unique par paiement).</p>
 */
public class WalletVault {

    public static final String PREFIX = "wt_";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    public enum State { ACTIVE, REVOKED }

    public record TokenRecord(UUID id, UUID cardRef, String tokenHash, String panEncrypted, String bin, String last4,
                              int expiryMonth, int expiryYear, State state, Instant createdAt, Instant expiresAt) {
    }

    /** Ce que le switch retrouve derrière un jeton. Le numéro n'apparaît jamais dans toString(). */
    public record Card(String number, int expiryMonth, int expiryYear) {
        public String masked() {
            return number.substring(0, 6) + "******" + number.substring(number.length() - 4);
        }

        @Override
        public String toString() {
            return "Card[" + masked() + "]";
        }
    }

    public interface TokenStore {
        void save(TokenRecord record);

        Optional<TokenRecord> findByHash(String tokenHash);

        /** Révoque tous les jetons actifs de cette carte ; rend le nombre de jetons révoqués. */
        int revokeByCardRef(UUID cardRef);
    }

    private final TokenStore store;
    private final byte[] aesKey;
    private final byte[] hmacKey;
    private final Duration ttl;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public WalletVault(TokenStore store, byte[] aesKey, byte[] hmacKey, Duration ttl, Clock clock) {
        if (aesKey == null || aesKey.length != 32) {
            throw new IllegalArgumentException("La clé du coffre doit faire exactement 32 octets");
        }
        this.store = store;
        this.aesKey = aesKey.clone();
        this.hmacKey = hmacKey.clone();
        this.ttl = ttl;
        this.clock = clock;
    }

    /** Crée un jeton pour la carte. Les jetons précédents de la même carte sont révoqués (un seul actif à la fois). */
    public String enroll(UUID cardRef, String pan, int expiryMonth, int expiryYear) {
        if (pan == null || !pan.matches("^[0-9]{16}$")) {
            throw new SwitchException(400, "VALIDATION_ERROR", "Numéro de carte invalide");
        }
        byte[] raw = new byte[32];
        random.nextBytes(raw);
        String token = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        Instant now = clock.instant();
        store.revokeByCardRef(cardRef);
        store.save(new TokenRecord(UUID.randomUUID(), cardRef, hash(token), encrypt(pan), pan.substring(0, 6),
                pan.substring(12), expiryMonth, expiryYear, State.ACTIVE, now, now.plus(ttl)));
        return token;
    }

    /** La carte derrière un jeton valable, ou vide (inconnu, révoqué ou expiré : on ne dit pas lequel). */
    public Optional<Card> resolve(String token) {
        if (token == null || !token.startsWith(PREFIX) || token.length() > 100) {
            return Optional.empty();
        }
        return store.findByHash(hash(token))
                .filter(r -> r.state() == State.ACTIVE && r.expiresAt().isAfter(clock.instant()))
                .map(r -> new Card(decrypt(r.panEncrypted()), r.expiryMonth(), r.expiryYear()));
    }

    public int revoke(UUID cardRef) {
        return store.revokeByCardRef(cardRef);
    }

    private String hash(String token) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(hmacKey, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(("WT|" + token).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private String encrypt(String pan) {
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(aesKey, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            byte[] enc = cipher.doFinal(pan.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[iv.length + enc.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(enc, 0, out, iv.length, enc.length);
            return Base64.getEncoder().encodeToString(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Chiffrement impossible", e);
        }
    }

    private String decrypt(String stored) {
        try {
            byte[] in = Base64.getDecoder().decode(stored);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(aesKey, "AES"), new GCMParameterSpec(TAG_BITS, in, 0, IV_BYTES));
            return new String(cipher.doFinal(in, IV_BYTES, in.length - IV_BYTES), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Déchiffrement impossible", e);
        }
    }
}
