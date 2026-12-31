package com.bankati.switching.core;

/** Erreur d'appel (pas un refus de paiement, qui est une réponse normale). */
public class SwitchException extends RuntimeException {

    private final String code;
    private final int httpStatus;

    public SwitchException(int httpStatus, String code, String message) {
        super(message);
        this.httpStatus = httpStatus;
        this.code = code;
    }

    public String code() {
        return code;
    }

    public int httpStatus() {
        return httpStatus;
    }
}
