package com.bankati.switching.core;

import java.time.Instant;
import java.util.UUID;

import com.bankati.switching.core.Types.AuthCommand;
import com.bankati.switching.core.Types.AuthResult;

/** Appels vers une banque émettrice. */
public interface IssuerGateway {

    AuthResult authorize(String issuerUrl, AuthCommand command);

    AuthResult otp(String issuerUrl, UUID transactionId, String otp);

    /** Retourne la date de capture chez l'émetteur. */
    Instant capture(String issuerUrl, UUID transactionId, long amountCents);

    void reverse(String issuerUrl, UUID transactionId, String reason);

    /** Retourne la date du remboursement chez l'émetteur. */
    Instant refund(String issuerUrl, UUID refundId, UUID transactionId, long amountCents);
}
