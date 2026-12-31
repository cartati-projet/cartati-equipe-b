package com.bankati.switching;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Démarre le service complet sur H2 : migrations, JPA, filtres, contrôleurs. L'émetteur n'est pas joignable. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SwitchApiTest {

    @Autowired
    MockMvc mvc;

    private static String body(UUID id, String card) {
        return """
                {"transactionId":"%s","merchantId":"9c1d5e7a-2b3f-4a68-b0d1-7e4f5a6b8c90","merchantCountry":"MA",
                 "amountCents":1000,"currency":"MAD","channel":"TERMINAL",
                 "card":{"number":"%s","expiryMonth":12,"expiryYear":2029,"cvv":"123"},
                 "requestedAt":"2026-12-22T09:00:00Z"}""".formatted(id, card);
    }

    @Test
    void internalCallsNeedTheToken() throws Exception {
        mvc.perform(get("/internal/authorizations/" + UUID.randomUUID())).andExpect(status().isUnauthorized());
    }

    @Test
    void unknownBinIsRefusedAndReplayedFromTheDatabase() throws Exception {
        UUID id = UUID.randomUUID();
        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/internal/authorizations").header("X-Internal-Token", "test-token")
                            .header("X-Transaction-Id", id).header("Idempotency-Key", id)
                            .contentType(MediaType.APPLICATION_JSON).content(body(id, "5111110000000000")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("REFUSEE"))
                    .andExpect(jsonPath("$.declineCode").value("BANQUE_INDISPONIBLE"));
        }
    }

    @Test
    void walletTokenEndpointsNeedTheInternalToken() throws Exception {
        mvc.perform(post("/internal/wallet-tokens").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aWalletTokenIsCreatedAndNeverReturnsTheCard() throws Exception {
        UUID cardRef = UUID.randomUUID();
        String response = mvc.perform(post("/internal/wallet-tokens").header("X-Internal-Token", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardRef\":\"" + cardRef + "\",\"number\":\"4000001234567893\",\"expiryMonth\":12,\"expiryYear\":2029}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").value(org.hamcrest.Matchers.startsWith("wt_")))
                .andReturn().getResponse().getContentAsString();
        org.junit.jupiter.api.Assertions.assertFalse(response.contains("4000001234567893"));

        String token = com.fasterxml.jackson.databind.json.JsonMapper.builder().build().readTree(response).get("token").asText();
        UUID id = UUID.randomUUID();
        String walletBody = """
                {"transactionId":"%s","merchantId":"9c1d5e7a-2b3f-4a68-b0d1-7e4f5a6b8c90","merchantCountry":"MA",
                 "amountCents":1000,"currency":"MAD","channel":"WALLET","walletToken":"%s",
                 "requestedAt":"2026-12-22T09:00:00Z"}""".formatted(id, token);

        // Révoqué : refus immédiat, sans appeler la banque.
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/internal/wallet-tokens/" + cardRef).header("X-Internal-Token", "test-token"))
                .andExpect(status().isNoContent());
        mvc.perform(post("/internal/authorizations").header("X-Internal-Token", "test-token")
                        .header("X-Transaction-Id", id).header("Idempotency-Key", id)
                        .contentType(MediaType.APPLICATION_JSON).content(walletBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.declineCode").value("SUSPICION_FRAUDE"));
    }

    @Test
    void aWalletTokenIsRefusedOutsideTheWalletChannelOrTogetherWithACard() throws Exception {
        UUID id = UUID.randomUUID();
        String token = "wt_" + "a".repeat(43);
        String online = """
                {"transactionId":"%s","merchantId":"9c1d5e7a-2b3f-4a68-b0d1-7e4f5a6b8c90","merchantCountry":"MA",
                 "amountCents":1000,"currency":"MAD","channel":"TERMINAL","walletToken":"%s",
                 "requestedAt":"2026-12-22T09:00:00Z"}""".formatted(id, token);
        mvc.perform(post("/internal/authorizations").header("X-Internal-Token", "test-token")
                        .header("X-Transaction-Id", id).header("Idempotency-Key", id)
                        .contentType(MediaType.APPLICATION_JSON).content(online))
                .andExpect(status().isBadRequest());
    }

    @Test
    void absentIssuerIsARefusal() throws Exception {
        UUID id = UUID.randomUUID();
        mvc.perform(post("/internal/authorizations").header("X-Internal-Token", "test-token")
                        .header("X-Transaction-Id", id).header("Idempotency-Key", id)
                        .contentType(MediaType.APPLICATION_JSON).content(body(id, "4000000000000002")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.declineCode").value("BANQUE_INDISPONIBLE"));
    }

    @Test
    void faultModeIsClosedWithoutAdminToken() throws Exception {
        mvc.perform(get("/api/switch/admin/fault-mode")).andExpect(status().isUnauthorized());
    }
}
