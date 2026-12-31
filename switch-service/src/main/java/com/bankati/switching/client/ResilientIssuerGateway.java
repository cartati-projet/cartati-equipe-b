package com.bankati.switching.client;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;

import com.bankati.switching.core.IssuerException;
import com.bankati.switching.core.IssuerException.Kind;
import com.bankati.switching.core.IssuerGateway;
import com.bankati.switching.core.Types.AuthCommand;
import com.bankati.switching.core.Types.AuthResult;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;

/**
 * Resilience4j sur les autorisations seulement. Le nouvel essai ne concerne QUE les demandes jamais parties
 * (NOT_SENT) : on ne rejoue jamais un débit au résultat inconnu. Les annulations, captures et remboursements
 * sont relancés par la tâche de fond, le disjoncteur ne doit pas les bloquer.
 */
public class ResilientIssuerGateway implements IssuerGateway {

    private final IssuerGateway next;
    private final CircuitBreaker breaker = CircuitBreaker.of("issuer", CircuitBreakerConfig.custom()
            .slidingWindowSize(10).minimumNumberOfCalls(5).failureRateThreshold(50)
            .waitDurationInOpenState(Duration.ofSeconds(10)).permittedNumberOfCallsInHalfOpenState(2)
            .recordException(e -> e instanceof IssuerException i && i.kind() != Kind.REJECTED)
            .build());
    private final Retry retry = Retry.of("issuer", RetryConfig.custom()
            .maxAttempts(2).waitDuration(Duration.ofMillis(200))
            .retryOnException(e -> e instanceof IssuerException i && i.kind() == Kind.NOT_SENT)
            .build());

    public ResilientIssuerGateway(IssuerGateway next) {
        this.next = next;
    }

    @Override
    public AuthResult authorize(String url, AuthCommand command) {
        Supplier<AuthResult> once = () -> next.authorize(url, command);
        try {
            return CircuitBreaker.decorateSupplier(breaker, Retry.decorateSupplier(retry, once)).get();
        } catch (CallNotPermittedException e) {
            throw new IssuerException(Kind.NOT_SENT);
        }
    }

    @Override
    public AuthResult otp(String url, UUID id, String otp) {
        return next.otp(url, id, otp);
    }

    @Override
    public Instant capture(String url, UUID id, long amountCents) {
        return next.capture(url, id, amountCents);
    }

    @Override
    public void reverse(String url, UUID id, String reason) {
        next.reverse(url, id, reason);
    }

    @Override
    public Instant refund(String url, UUID refundId, UUID id, long amountCents) {
        return next.refund(url, refundId, id, amountCents);
    }
}
