-- Coffre des jetons de portefeuille. Le jeton n'est jamais stocké (empreinte seulement), le numéro est chiffré, le CVV jamais.
CREATE TABLE wallet_tokens (
    id            UUID PRIMARY KEY,
    card_ref      UUID NOT NULL,
    token_hash    VARCHAR(64) NOT NULL UNIQUE,
    pan_encrypted VARCHAR(200) NOT NULL,
    bin           VARCHAR(6) NOT NULL,
    last4         VARCHAR(4) NOT NULL,
    expiry_month  INT NOT NULL,
    expiry_year   INT NOT NULL,
    state         VARCHAR(10) NOT NULL,
    created_at    TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    expires_at    TIMESTAMP(6) WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_wallet_card_ref ON wallet_tokens (card_ref, state);
