package com.bankati.switching.core;

/** La distinction essentielle : la demande a-t-elle pu atteindre la banque ? */
public class IssuerException extends RuntimeException {

    public enum Kind {
        /** Jamais partie (connexion refusée, disjoncteur ouvert) : rien à annuler. */
        NOT_SENT,
        /** Partie, résultat inconnu (délai dépassé, erreur 5xx) : il faut annuler, jamais rejouer un débit. */
        UNKNOWN_OUTCOME,
        /** La banque a répondu par une erreur 4xx : elle n'a rien fait. */
        REJECTED
    }

    private final Kind kind;
    private final int httpStatus;

    public IssuerException(Kind kind, int httpStatus) {
        super(kind + (httpStatus > 0 ? " HTTP " + httpStatus : ""));
        this.kind = kind;
        this.httpStatus = httpStatus;
    }

    public IssuerException(Kind kind) {
        this(kind, 0);
    }

    public Kind kind() {
        return kind;
    }

    public int httpStatus() {
        return httpStatus;
    }
}
