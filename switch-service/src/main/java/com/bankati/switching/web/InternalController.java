package com.bankati.switching.web;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.MDC;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.bankati.switching.core.RefundOp;
import com.bankati.switching.core.SwitchEngine;
import com.bankati.switching.core.SwitchException;
import com.bankati.switching.core.Types.AuthCommand;
import com.bankati.switching.core.Types.AuthResult;
import com.bankati.switching.core.Types.Decline;
import com.bankati.switching.core.WalletVault;
import com.bankati.switching.core.Types.Operation;
import com.bankati.switching.core.Types.Status;
import com.bankati.switching.persistence.OperationEntity;
import com.bankati.switching.persistence.Repositories;

import jakarta.validation.Valid;

/** Appels de l'acquéreur (équipe A) et de clearing-service. Protégés par X-Internal-Token. */
@RestController
@RequestMapping("/internal")
public class InternalController {

    public record TransactionView(UUID transactionId, Status status, long amountCents, String currency,
                                  String cardMasked, java.time.Instant createdAt) {
    }

    public record WalletTokenCreated(String token) {
        @Override
        public String toString() {
            return "WalletTokenCreated[***]";
        }
    }

    private final SwitchEngine engine;
    private final Repositories.Transactions transactions;
    private final Repositories.Outbox outbox;
    private final WalletVault vault;
    private final Clock clock;

    public InternalController(SwitchEngine engine, Repositories.Transactions transactions,
                              Repositories.Outbox outbox, WalletVault vault, Clock clock) {
        this.engine = engine;
        this.transactions = transactions;
        this.outbox = outbox;
        this.vault = vault;
        this.clock = clock;
    }

    /** Appelé par l'émetteur quand un porteur ajoute sa carte à son portefeuille. Le jeton n'est rendu qu'ici, une fois. */
    @PostMapping("/wallet-tokens")
    public WalletTokenCreated createWalletToken(@Valid @RequestBody Requests.WalletEnrollment r) {
        return new WalletTokenCreated(vault.enroll(r.cardRef(), r.number(), r.expiryMonth(), r.expiryYear()));
    }

    /** Appelé par l'émetteur quand le porteur retire sa carte du portefeuille : tous les jetons de la carte sont révoqués. */
    @DeleteMapping("/wallet-tokens/{cardRef}")
    public ResponseEntity<Void> revokeWalletTokens(@PathVariable UUID cardRef) {
        vault.revoke(cardRef);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/authorizations")
    public AuthResult authorize(@RequestHeader("X-Transaction-Id") String header,
                                @RequestHeader("Idempotency-Key") String key,
                                @Valid @RequestBody Requests.Authorization r) {
        String id = r.transactionId().toString();
        if (!id.equalsIgnoreCase(header) || !id.equalsIgnoreCase(key)) {
            throw new SwitchException(400, "VALIDATION_ERROR",
                    "X-Transaction-Id et Idempotency-Key doivent être égaux à transactionId");
        }
        if (r.walletToken() != null) {
            // Paiement par portefeuille : le jeton est remplacé par la carte, sans CVV. Jeton inconnu, révoqué ou expiré :
            // refus immédiat (on ne dit pas pourquoi). Un jeton se vérifie avant tout appel à la banque.
            Optional<WalletVault.Card> card = vault.resolve(r.walletToken());
            if (card.isEmpty()) {
                return new AuthResult(r.transactionId(), Status.REFUSEE, Decline.SUSPICION_FRAUDE, false, null,
                        clock.instant());
            }
            return engine.authorize(new AuthCommand(r.transactionId(), r.merchantId(), r.merchantCountry(),
                    r.amountCents(), r.currency(), r.channel(), card.get().number(), card.get().expiryMonth(),
                    card.get().expiryYear(), null, r.requestedAt()));
        }
        return engine.authorize(new AuthCommand(r.transactionId(), r.merchantId(), r.merchantCountry(),
                r.amountCents(), r.currency(), r.channel(), r.card().number(), r.card().expiryMonth(),
                r.card().expiryYear(), r.card().cvv(), r.requestedAt()));
    }

    @PostMapping("/authorizations/{id}/otp")
    public AuthResult otp(@PathVariable UUID id, @Valid @RequestBody Requests.Otp body) {
        return tagged(id, () -> engine.otp(id, body.otp()));
    }

    @GetMapping("/authorizations/{id}")
    public AuthResult status(@PathVariable UUID id) {
        return engine.status(id);
    }

    @PostMapping("/captures/{id}")
    public AuthResult capture(@PathVariable UUID id, @Valid @RequestBody Requests.Capture body) {
        return tagged(id, () -> engine.capture(id, body.amountCents()));
    }

    @PostMapping("/cancellations/{id}")
    public AuthResult cancel(@PathVariable UUID id, @Valid @RequestBody Requests.Cancellation body) {
        return tagged(id, () -> engine.cancel(id, body.reason()));
    }

    @PostMapping("/refunds")
    public RefundOp refund(@Valid @RequestBody Requests.Refund r) {
        return tagged(r.transactionId(), () -> engine.refund(r.refundId(), r.transactionId(), r.amountCents()));
    }

    @GetMapping("/transactions")
    public List<TransactionView> list(@RequestParam("date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                      @RequestParam(required = false) Status status) {
        return transactions.createdBetween(date.atStartOfDay().toInstant(ZoneOffset.UTC),
                        date.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC)).stream()
                .map(e -> e.toDomain())
                .filter(t -> status == null || t.status == status)
                .map(t -> new TransactionView(t.transactionId, t.status, t.amountCents, t.currency, t.cardMasked,
                        t.createdAt))
                .toList();
    }

    /** Rattrapage pour la compensation : toutes les captures et remboursements d'un jour UTC. */
    @GetMapping("/clearing-operations")
    public List<Operation> operations(@RequestParam("date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return outbox.findByOccurredAtGreaterThanEqualAndOccurredAtLessThanOrderById(
                        date.atStartOfDay().toInstant(ZoneOffset.UTC),
                        date.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC))
                .stream().map(OperationEntity::toDomain).toList();
    }

    private static <T> T tagged(UUID id, java.util.function.Supplier<T> action) {
        MDC.put("transactionId", id.toString());
        return action.get();
    }
}
