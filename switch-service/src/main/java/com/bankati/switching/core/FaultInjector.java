package com.bankati.switching.core;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;

import com.bankati.switching.core.IssuerException.Kind;
import com.bankati.switching.core.Types.AuthCommand;
import com.bankati.switching.core.Types.AuthResult;

/**
 * Mode panne (cahier des charges, section 8) : il se place entre le switch et l'émetteur.
 * SLOW et LOST_RESPONSE touchent l'autorisation et l'OTP ; UNAVAILABLE et DUPLICATE touchent tous les appels.
 */
public class FaultInjector implements IssuerGateway {

    public enum Mode { NONE, SLOW, UNAVAILABLE, LOST_RESPONSE, DUPLICATE }

    public record Setting(Mode mode, long delayMs) {
    }

    private final IssuerGateway real;
    private final Duration issuerTimeout;
    private volatile Setting setting = new Setting(Mode.NONE, 0);

    public FaultInjector(IssuerGateway real, Duration issuerTimeout) {
        this.real = real;
        this.issuerTimeout = issuerTimeout;
    }

    public Setting setting() {
        return setting;
    }

    public void set(Mode mode, long delayMs) {
        this.setting = new Setting(mode, Math.max(0, delayMs));
    }

    @Override
    public AuthResult authorize(String url, AuthCommand command) {
        return decision(() -> real.authorize(url, command));
    }

    @Override
    public AuthResult otp(String url, UUID id, String otp) {
        return decision(() -> real.otp(url, id, otp));
    }

    @Override
    public Instant capture(String url, UUID id, long amountCents) {
        return other(() -> real.capture(url, id, amountCents));
    }

    @Override
    public void reverse(String url, UUID id, String reason) {
        other(() -> {
            real.reverse(url, id, reason);
            return null;
        });
    }

    @Override
    public Instant refund(String url, UUID refundId, UUID id, long amountCents) {
        return other(() -> real.refund(url, refundId, id, amountCents));
    }

    private <T> T decision(Supplier<T> call) {
        Setting s = setting;
        switch (s.mode()) {
            case SLOW -> {
                if (s.delayMs() >= issuerTimeout.toMillis()) {
                    // Banque trop lente : elle traite quand même la demande, mais le switch n'attend plus.
                    sleep(issuerTimeout.toMillis());
                    call.get();
                    throw new IssuerException(Kind.UNKNOWN_OUTCOME);
                }
                sleep(s.delayMs());
                return call.get();
            }
            case LOST_RESPONSE -> {
                call.get();
                throw new IssuerException(Kind.UNKNOWN_OUTCOME);
            }
            default -> {
                return other(call);
            }
        }
    }

    private <T> T other(Supplier<T> call) {
        Mode mode = setting.mode();
        if (mode == Mode.UNAVAILABLE) {
            throw new IssuerException(Kind.NOT_SENT);
        }
        if (mode == Mode.DUPLICATE) {
            call.get();
        }
        return call.get();
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IssuerException(Kind.UNKNOWN_OUTCOME);
        }
    }
}
