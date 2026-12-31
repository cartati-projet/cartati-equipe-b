package com.bankati.switching.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.bankati.switching.core.WalletVault.TokenRecord;
import com.bankati.switching.core.WalletVault.TokenStore;

/** Branche le coffre (Java pur) sur la base. */
@Component
public class JpaTokenStore implements TokenStore {

    private final Repositories.WalletTokens tokens;

    public JpaTokenStore(Repositories.WalletTokens tokens) {
        this.tokens = tokens;
    }

    @Override
    @Transactional
    public void save(TokenRecord record) {
        tokens.save(WalletTokenEntity.of(record));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TokenRecord> findByHash(String tokenHash) {
        return tokens.findByTokenHash(tokenHash).map(WalletTokenEntity::toRecord);
    }

    @Override
    @Transactional
    public int revokeByCardRef(UUID cardRef) {
        return tokens.revokeActive(cardRef);
    }
}
