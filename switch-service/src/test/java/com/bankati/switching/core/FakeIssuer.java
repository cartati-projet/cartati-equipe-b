package com.bankati.switching.core;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.bankati.switching.core.IssuerException.Kind;
import com.bankati.switching.core.Types.AuthCommand;
import com.bankati.switching.core.Types.AuthResult;
import com.bankati.switching.core.Types.Channel;
import com.bankati.switching.core.Types.Decline;
import com.bankati.switching.core.Types.Status;

/** Banque simulée : elle compte les appels et peut échouer à la demande. */
class FakeIssuer implements IssuerGateway {

    final List<String> calls = new ArrayList<>();
    Decline decline;
    Kind failAuthorize;
    Kind failOtp;
    Kind failReverse;
    Kind failCapture;
    Kind failRefund;
    Runnable duringAuthorize = () -> { };

    long count(String name) {
        synchronized (calls) {
            return calls.stream().filter(name::equals).count();
        }
    }

    private void call(String name, Kind failure) {
        synchronized (calls) {
            calls.add(name);
        }
        if (failure != null) {
            throw new IssuerException(failure);
        }
    }

    @Override
    public AuthResult authorize(String url, AuthCommand c) {
        call("authorize", failAuthorize);
        duringAuthorize.run();
        if (decline != null) {
            return new AuthResult(c.transactionId(), Status.REFUSEE, decline, false, null, Instant.now());
        }
        boolean online = c.channel() == Channel.ONLINE;
        return new AuthResult(c.transactionId(), online ? Status.EN_ATTENTE : Status.AUTORISEE, null, online,
                online ? null : "AUTH01", Instant.now());
    }

    @Override
    public AuthResult otp(String url, UUID id, String otp) {
        call("otp", failOtp);
        boolean ok = "123456".equals(otp);
        return new AuthResult(id, ok ? Status.AUTORISEE : Status.REFUSEE, ok ? null : Decline.OTP_INVALIDE, false,
                ok ? "AUTH02" : null, Instant.now());
    }

    @Override
    public Instant capture(String url, UUID id, long amount) {
        call("capture", failCapture);
        return Instant.parse("2026-12-22T10:00:00Z");
    }

    @Override
    public void reverse(String url, UUID id, String reason) {
        call("reverse", failReverse);
    }

    @Override
    public Instant refund(String url, UUID refundId, UUID id, long amount) {
        call("refund", failRefund);
        return Instant.parse("2026-12-22T11:00:00Z");
    }
}
