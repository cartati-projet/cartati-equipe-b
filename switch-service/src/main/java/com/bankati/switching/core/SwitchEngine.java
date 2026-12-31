package com.bankati.switching.core;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.bankati.switching.core.IssuerException.Kind;
import com.bankati.switching.core.Types.AuthCommand;
import com.bankati.switching.core.Types.AuthResult;
import com.bankati.switching.core.Types.Decline;
import com.bankati.switching.core.Types.JournalEntry;
import com.bankati.switching.core.Types.Operation;
import com.bankati.switching.core.Types.OperationType;
import com.bankati.switching.core.Types.RefundState;
import com.bankati.switching.core.Types.Status;

/**
 * Le cœur du switch. Règle d'or : aucun appel à l'émetteur ne se fait sous verrou de base de données, et le
 * résultat d'un appel n'est appliqué que si la transaction est toujours dans l'état attendu.
 */
public class SwitchEngine {

    public record Settings(Duration staleInFlight, Duration otpWait, Duration duplicateWait, byte[] hmacKey) {
    }

    private final Store store;
    private final IssuerGateway issuer;
    private final Function<String, Optional<String>> routes;
    private final FraudRules fraud;
    private final Settings settings;
    private final Clock clock;

    public SwitchEngine(Store store, IssuerGateway issuer, Function<String, Optional<String>> routes,
                        FraudRules fraud, Settings settings, Clock clock) {
        this.store = store;
        this.issuer = issuer;
        this.routes = routes;
        this.fraud = fraud;
        this.settings = settings;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- autorisation

    public AuthResult authorize(AuthCommand cmd) {
        Instant now = clock.instant();
        SwitchTx tx = new SwitchTx();
        tx.transactionId = cmd.transactionId();
        tx.cardHash = hmac(cmd.cardNumber());
        // Le CVV n'entre pas dans l'empreinte : même sous forme de condensat, on ne le conserve pas.
        tx.fingerprint = hmac(String.join("|", cmd.merchantId().toString(), String.valueOf(cmd.merchantCountry()),
                Long.toString(cmd.amountCents()), cmd.currency(), cmd.channel().name(), cmd.cardNumber(),
                cmd.expiryMonth() + "/" + cmd.expiryYear()));
        tx.merchantId = cmd.merchantId();
        tx.merchantCountry = cmd.merchantCountry();
        tx.amountCents = cmd.amountCents();
        tx.currency = cmd.currency();
        tx.channel = cmd.channel();
        tx.cardMasked = cmd.maskedCard();
        tx.issuerUrl = routes.apply(cmd.bin()).orElse(null);
        tx.status = Status.EN_ATTENTE;
        tx.createdAt = now;
        tx.updatedAt = now;

        if (!store.insert(tx)) {
            return replay(tx);
        }
        journal(tx.transactionId, "RECEPTION", Status.EN_ATTENTE, tx.cardMasked, 0);

        Optional<String> suspicion = fraud.check(store, tx.cardHash, tx.merchantCountry, tx.amountCents, now);
        if (suspicion.isPresent()) {
            return refuse(tx.transactionId, Decline.SUSPICION_FRAUDE, "ANTI_FRAUDE " + suspicion.get());
        }
        if (tx.issuerUrl == null) {
            return refuse(tx.transactionId, Decline.BANQUE_INDISPONIBLE, "BIN_INCONNU " + cmd.bin());
        }
        long start = System.nanoTime();
        try {
            AuthResult answer = issuer.authorize(tx.issuerUrl, cmd);
            return apply(tx.transactionId, answer, "REPONSE_EMETTEUR", since(start));
        } catch (IssuerException e) {
            if (e.kind() == Kind.UNKNOWN_OUTCOME) {
                return timeout(tx.transactionId, since(start));
            }
            return refuse(tx.transactionId, Decline.BANQUE_INDISPONIBLE, "EMETTEUR_" + e.getMessage());
        }
    }

    /** Même transactionId : jamais de second envoi à la banque, on rend la réponse de la première demande. */
    private AuthResult replay(SwitchTx wanted) {
        long deadline = System.nanoTime() + settings.duplicateWait().toNanos();
        SwitchTx existing = get(wanted.transactionId);
        // Une annulation reçue avant la demande n'a pas d'empreinte : la demande tardive est écartée.
        if (existing.fingerprint != null && !existing.fingerprint.equals(wanted.fingerprint)) {
            throw new SwitchException(409, "IDEMPOTENCY_CONFLICT",
                    "Identifiant déjà utilisé avec un contenu différent");
        }
        while (existing.inFlight() && System.nanoTime() < deadline) {
            pause();
            existing = get(wanted.transactionId);
        }
        journal(wanted.transactionId, "DOUBLON", existing.status, "réponse rejouée", 0);
        return result(existing);
    }

    public AuthResult otp(UUID id, String otp) {
        SwitchTx tx = get(id);
        if (tx.status != Status.EN_ATTENTE || !tx.otpRequired) {
            return result(tx);
        }
        long start = System.nanoTime();
        try {
            return apply(id, issuer.otp(tx.issuerUrl, id, otp), "OTP", since(start));
        } catch (IssuerException e) {
            if (e.kind() == Kind.UNKNOWN_OUTCOME) {
                return timeout(id, since(start));
            }
            journal(id, "OTP", tx.status, "EMETTEUR_" + e.getMessage(), since(start));
            throw unavailable();
        }
    }

    public AuthResult status(UUID id) {
        return result(get(id));
    }

    private AuthResult apply(UUID id, AuthResult answer, String step, long durationMs) {
        AuthResult applied = store.locked(id, tx -> {
            if (tx.status != Status.EN_ATTENTE) {
                return result(tx); // annulée entre-temps : la réponse tardive ne change rien
            }
            tx.status = answer.status();
            tx.declineCode = answer.declineCode();
            tx.otpRequired = answer.status() == Status.EN_ATTENTE && answer.otpRequired();
            tx.authorizationCode = answer.authorizationCode();
            tx.updatedAt = clock.instant();
            return result(tx);
        });
        journal(id, step, applied.status(), applied.declineCode() == null ? "" : applied.declineCode().name(),
                durationMs);
        return applied;
    }

    private AuthResult refuse(UUID id, Decline code, String detail) {
        AuthResult refused = store.locked(id, tx -> {
            if (tx.status == Status.EN_ATTENTE) {
                tx.status = Status.REFUSEE;
                tx.declineCode = code;
                tx.otpRequired = false;
                tx.updatedAt = clock.instant();
            }
            return result(tx);
        });
        journal(id, "REFUS", refused.status(), detail, 0);
        return refused;
    }

    /** Aucune réponse : la transaction est annulée tout de suite et le reversal est mis en file. */
    private AuthResult timeout(UUID id, long durationMs) {
        AuthResult cancelled = store.locked(id, tx -> {
            if (tx.status == Status.EN_ATTENTE) {
                tx.declineCode = Decline.BANQUE_INDISPONIBLE;
                markForReversal(tx, "TIMEOUT_NO_RESPONSE");
            }
            return result(tx);
        });
        journal(id, "TIMEOUT", cancelled.status(), "reversal programmé", durationMs);
        return cancelled;
    }

    private void markForReversal(SwitchTx tx, String reason) {
        tx.status = Status.ANNULEE;
        tx.otpRequired = false;
        tx.reversalPending = tx.issuerUrl != null;
        tx.reversalReason = reason;
        tx.attempts = 0;
        tx.nextAttemptAt = clock.instant();
        tx.updatedAt = clock.instant();
    }

    // ---------------------------------------------------------------- annulation

    public AuthResult cancel(UUID id, String reason) {
        if (store.find(id).isEmpty()) {
            SwitchTx tombstone = new SwitchTx();
            tombstone.transactionId = id;
            tombstone.status = Status.ANNULEE;
            tombstone.createdAt = clock.instant();
            tombstone.updatedAt = tombstone.createdAt;
            if (store.insert(tombstone)) {
                journal(id, "ANNULATION", Status.ANNULEE, "reçue avant la demande", 0);
                return result(tombstone);
            }
        }
        AuthResult result = store.locked(id, tx -> {
            if (tx.status == Status.CAPTUREE || tx.status == Status.REMBOURSEE || tx.capturePending) {
                throw new SwitchException(409, "INVALID_STATE_TRANSITION",
                        "Annulation impossible après capture : utiliser un remboursement");
            }
            if (tx.status == Status.EN_ATTENTE || tx.status == Status.AUTORISEE) {
                markForReversal(tx, reason);
            }
            return result(tx);
        });
        journal(id, "ANNULATION", result.status(), reason, 0);
        attemptReversal(id);
        return result;
    }

    private void attemptReversal(UUID id) {
        SwitchTx tx = get(id);
        if (!tx.reversalPending) {
            return;
        }
        try {
            issuer.reverse(tx.issuerUrl, id, tx.reversalReason);
            store.locked(id, t -> {
                t.reversalPending = false;
                t.updatedAt = clock.instant();
                return null;
            });
            journal(id, "REVERSAL", Status.ANNULEE, "confirmé", 0);
        } catch (IssuerException e) {
            // 409 : la banque dit que la transaction est capturée. Réessayer ne sert à rien, il faut regarder.
            boolean hopeless = e.kind() == Kind.REJECTED && e.httpStatus() == 409;
            store.locked(id, t -> {
                t.reversalPending = !hopeless;
                backoff(t);
                return null;
            });
            journal(id, "REVERSAL", Status.ANNULEE,
                    (hopeless ? "ALERTE refusé par la banque " : "échec, nouvel essai ") + e.getMessage(), 0);
        }
    }

    /** 1 s, 2 s, 4 s... puis toutes les 60 s, sans abandon : une provision ne doit pas rester bloquée. */
    private void backoff(SwitchTx t) {
        t.attempts++;
        t.nextAttemptAt = clock.instant().plusSeconds(Math.min(60, 1L << Math.min(6, t.attempts - 1)));
        t.updatedAt = clock.instant();
    }

    // ---------------------------------------------------------------- capture

    public AuthResult capture(UUID id, long amountCents) {
        AuthResult before = store.locked(require(id), tx -> {
            if (tx.status == Status.CAPTUREE || tx.status == Status.REMBOURSEE) {
                requireAmount(tx, amountCents);
                return result(tx);
            }
            if (tx.status != Status.AUTORISEE) {
                throw new SwitchException(409, "INVALID_STATE_TRANSITION",
                        "Capture impossible depuis le statut " + tx.status);
            }
            requireAmount(tx, amountCents);
            tx.capturePending = true;
            tx.attempts = 0;
            // Délai avant reprise par la tâche de fond : l'appel en cours a le temps de finir.
            tx.nextAttemptAt = clock.instant().plus(settings.staleInFlight());
            tx.updatedAt = clock.instant();
            return result(tx);
        });
        if (before.status() != Status.AUTORISEE) {
            return before;
        }
        attemptCapture(id);
        SwitchTx after = get(id);
        if (after.capturePending) {
            throw unavailable();
        }
        if (after.status == Status.AUTORISEE) {
            throw new SwitchException(409, "CAPTURE_REJECTED", "La banque a refusé la capture");
        }
        return result(after);
    }

    private void attemptCapture(UUID id) {
        SwitchTx tx = get(id);
        if (!tx.capturePending) {
            return;
        }
        try {
            Instant at = issuer.capture(tx.issuerUrl, id, tx.amountCents);
            store.locked(id, t -> {
                if (t.capturePending) {
                    t.capturePending = false;
                    t.status = Status.CAPTUREE;
                    t.updatedAt = clock.instant();
                    store.addOperation(operation(id, t, OperationType.CAPTURE, t.amountCents, at));
                }
                return null;
            });
            journal(id, "CAPTURE", Status.CAPTUREE, "", 0);
        } catch (IssuerException e) {
            store.locked(id, t -> {
                t.capturePending = e.kind() != Kind.REJECTED;
                backoff(t);
                return null;
            });
            journal(id, "CAPTURE", tx.status, "échec " + e.getMessage(), 0);
        }
    }

    private static void requireAmount(SwitchTx tx, long amountCents) {
        if (tx.amountCents != amountCents) {
            throw new SwitchException(400, "VALIDATION_ERROR", "Le montant capturé doit être le montant autorisé");
        }
    }

    // ---------------------------------------------------------------- remboursement

    public RefundOp refund(UUID refundId, UUID id, long amountCents) {
        store.locked(require(id), tx -> {
            Optional<RefundOp> previous = store.findRefund(refundId);
            if (previous.isPresent()) {
                RefundOp r = previous.get();
                if (!r.transactionId.equals(id) || r.amountCents != amountCents) {
                    throw new SwitchException(409, "IDEMPOTENCY_CONFLICT",
                            "refundId déjà utilisé avec un contenu différent");
                }
                return null;
            }
            if (tx.status != Status.CAPTUREE && tx.status != Status.REMBOURSEE) {
                throw new SwitchException(409, "INVALID_STATE_TRANSITION",
                        "Remboursement impossible depuis le statut " + tx.status);
            }
            // Les remboursements en attente comptent aussi : le cumul ne doit jamais dépasser la capture.
            long committed = store.refundsOf(id).stream().filter(r -> r.state != RefundState.FAILED)
                    .mapToLong(r -> r.amountCents).sum();
            if (amountCents > tx.amountCents - committed) {
                throw new SwitchException(409, "REFUND_EXCEEDS_CAPTURED",
                        "Le cumul des remboursements dépasserait le montant capturé");
            }
            RefundOp r = new RefundOp();
            r.refundId = refundId;
            r.transactionId = id;
            r.amountCents = amountCents;
            r.state = RefundState.PENDING;
            r.createdAt = clock.instant();
            store.saveRefund(r);
            return null;
        });
        attemptRefund(store.findRefund(refundId).orElseThrow());
        RefundOp done = store.findRefund(refundId).orElseThrow();
        if (done.state == RefundState.PENDING) {
            throw unavailable();
        }
        if (done.state == RefundState.FAILED) {
            throw new SwitchException(409, "REFUND_REJECTED", "La banque a refusé le remboursement");
        }
        return done;
    }

    private void attemptRefund(RefundOp refund) {
        if (refund.state != RefundState.PENDING) {
            return;
        }
        UUID id = refund.transactionId;
        SwitchTx tx = get(id);
        try {
            Instant at = issuer.refund(tx.issuerUrl, refund.refundId, id, refund.amountCents);
            store.locked(id, t -> {
                RefundOp r = store.findRefund(refund.refundId).orElseThrow();
                if (r.state == RefundState.PENDING) {
                    r.state = RefundState.DONE;
                    store.saveRefund(r);
                    t.status = Status.REMBOURSEE;
                    t.updatedAt = clock.instant();
                    store.addOperation(operation(r.refundId, t, OperationType.REFUND, r.amountCents, at));
                }
                return null;
            });
            journal(id, "REMBOURSEMENT", Status.REMBOURSEE, "", 0);
        } catch (IssuerException e) {
            if (e.kind() == Kind.REJECTED) {
                store.locked(id, t -> {
                    refund.state = RefundState.FAILED;
                    store.saveRefund(refund);
                    return null;
                });
            }
            journal(id, "REMBOURSEMENT", tx.status, "échec " + e.getMessage(), 0);
        }
    }

    // ---------------------------------------------------------------- reprise (tâche de fond)

    /** Appelée chaque seconde : rien n'est perdu si le service s'arrête ou si la banque est en panne. */
    public void recover() {
        Instant now = clock.instant();
        for (UUID id : store.staleInFlight(now.minus(settings.staleInFlight()))) {
            timeout(id, 0);
        }
        for (UUID id : store.expiredOtpWaits(now.minus(settings.otpWait()))) {
            store.locked(id, tx -> {
                if (tx.status == Status.EN_ATTENTE && tx.otpRequired) {
                    tx.declineCode = Decline.OTP_INVALIDE;
                    markForReversal(tx, "TIMEOUT_NO_RESPONSE");
                }
                return null;
            });
        }
        for (UUID id : store.dueRetries(now)) {
            isolated(id, () -> {
                attemptReversal(id);
                attemptCapture(id);
            });
        }
        List<RefundOp> refunds = store.pendingRefunds(now.minus(settings.staleInFlight()));
        for (RefundOp r : refunds) {
            isolated(r.transactionId, () -> attemptRefund(r));
        }
    }

    /** Une transaction en erreur ne doit pas empêcher la reprise des autres. */
    private void isolated(UUID id, Runnable task) {
        try {
            task.run();
        } catch (RuntimeException e) {
            journal(id, "REPRISE", null, "erreur " + e.getClass().getSimpleName(), 0);
        }
    }

    // ---------------------------------------------------------------- outils

    private SwitchTx get(UUID id) {
        return store.find(id).orElseThrow(
                () -> new SwitchException(404, "TRANSACTION_NOT_FOUND", "Transaction introuvable"));
    }

    private UUID require(UUID id) {
        return get(id).transactionId;
    }

    private static Operation operation(UUID operationId, SwitchTx t, OperationType type, long amount, Instant at) {
        return new Operation(operationId, t.transactionId, type, t.authorizationCode, amount, t.currency,
                t.cardMasked, t.merchantId, Objects.requireNonNull(at));
    }

    private static AuthResult result(SwitchTx tx) {
        return new AuthResult(tx.transactionId, tx.status, tx.declineCode, tx.otpRequired, tx.authorizationCode,
                tx.updatedAt);
    }

    private static SwitchException unavailable() {
        return new SwitchException(503, "SERVICE_UNAVAILABLE",
                "La banque ne répond pas : relancez la même demande, elle ne sera exécutée qu'une fois");
    }

    private void journal(UUID id, String step, Status status, String detail, long durationMs) {
        store.journal(new JournalEntry(id, step, status, detail, durationMs, clock.instant()));
    }

    private static long since(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    private static void pause() {
        try {
            Thread.sleep(25);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private String hmac(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(settings.hmacKey(), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
