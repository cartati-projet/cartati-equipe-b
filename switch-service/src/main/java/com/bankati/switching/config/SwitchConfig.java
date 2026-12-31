package com.bankati.switching.config;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import com.bankati.switching.client.HttpIssuerGateway;
import com.bankati.switching.client.ResilientIssuerGateway;
import com.bankati.switching.core.FaultInjector;
import com.bankati.switching.core.FraudRules;
import com.bankati.switching.core.Store;
import com.bankati.switching.core.WalletVault;
import com.bankati.switching.persistence.JpaTokenStore;
import com.bankati.switching.core.SwitchEngine;
import com.bankati.switching.persistence.Repositories;

/** Assemble le cœur (Java pur) avec la base, le client HTTP et les réglages. */
@Configuration
public class SwitchConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    @LoadBalanced
    public RestClient.Builder loadBalancedRestClientBuilder() {
        return RestClient.builder();
    }

    /** Disjoncteur( mode panne( HTTP ) ) : les pannes injectées sont vues par le disjoncteur comme de vraies. */
    @Bean
    public FaultInjector faultInjector(RestClient.Builder builder,
                                       @Value("${switch.internal-token:}") String token,
                                       @Value("${switch.issuer.connect-timeout}") Duration connect,
                                       @Value("${switch.issuer.read-timeout}") Duration read) {
        return new FaultInjector(new HttpIssuerGateway(builder, token, connect, read), read);
    }

    /** Coffre des jetons de portefeuille. SWITCH_VAULT_KEY : base64 de 32 octets (openssl rand -base64 32). */
    @Bean
    public WalletVault walletVault(JpaTokenStore store, Clock clock,
                                   @Value("${switch.vault-key}") String vaultKey,
                                   @Value("${switch.hmac-key}") String hmacKey,
                                   @Value("${switch.wallet.token-ttl}") Duration ttl) {
        byte[] key;
        try {
            key = java.util.Base64.getDecoder().decode(vaultKey);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("SWITCH_VAULT_KEY doit être du base64 (openssl rand -base64 32)");
        }
        if (key.length != 32) {
            throw new IllegalStateException("SWITCH_VAULT_KEY doit décoder exactement 32 octets");
        }
        return new WalletVault(store, key, hmacKey.getBytes(StandardCharsets.UTF_8), ttl, clock);
    }

    @Bean
    public SwitchEngine switchEngine(Store store, FaultInjector faults, Repositories.BinRoutes routes, Clock clock,
                                     @Value("${switch.hmac-key}") String hmacKey,
                                     @Value("${switch.stale-in-flight}") Duration staleInFlight,
                                     @Value("${switch.otp-wait}") Duration otpWait,
                                     @Value("${switch.issuer.read-timeout}") Duration read,
                                     @Value("${switch.fraud.max-per-window}") int maxPerWindow,
                                     @Value("${switch.fraud.window}") Duration window,
                                     @Value("${switch.fraud.max-amount-cents}") long maxAmount,
                                     @Value("${switch.fraud.country-window}") Duration countryWindow) {
        if (hmacKey.length() < 32) {
            throw new IllegalStateException("SWITCH_HMAC_KEY doit contenir au moins 32 caractères");
        }
        return new SwitchEngine(store, new ResilientIssuerGateway(faults),
                bin -> routes.findById(bin).map(r -> r.getBaseUrl()),
                new FraudRules(maxPerWindow, window, maxAmount, countryWindow),
                new SwitchEngine.Settings(staleInFlight, otpWait, read.plusSeconds(1),
                        hmacKey.getBytes(StandardCharsets.UTF_8)),
                clock);
    }
}
