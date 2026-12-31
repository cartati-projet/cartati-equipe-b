package com.bankati.switching.client;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.slf4j.MDC;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.bankati.switching.core.IssuerException;
import com.bankati.switching.core.IssuerException.Kind;
import com.bankati.switching.core.IssuerGateway;
import com.bankati.switching.core.Types.AuthCommand;
import com.bankati.switching.core.Types.AuthResult;

/** Contrat switch-issuer. Ne journalise jamais le corps des requêtes. */
public class HttpIssuerGateway implements IssuerGateway {

    record Status(UUID transactionId, String status, Instant updatedAt) {
    }

    record Refunded(Instant processedAt) {
    }

    private final RestClient client;
    private final String token;

    public HttpIssuerGateway(RestClient.Builder builder, String token, Duration connect, Duration read) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connect);
        factory.setReadTimeout(read);
        this.client = builder.requestFactory(factory).build();
        this.token = token;
    }

    @Override
    public AuthResult authorize(String url, AuthCommand c) {
        Map<String, Object> card = new LinkedHashMap<>();
        card.put("number", c.cardNumber());
        card.put("expiryMonth", c.expiryMonth());
        card.put("expiryYear", c.expiryYear());
        if (c.cvv() != null) {
            card.put("cvv", c.cvv());
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("transactionId", c.transactionId());
        body.put("merchantId", c.merchantId());
        body.put("merchantCountry", c.merchantCountry());
        body.put("amountCents", c.amountCents());
        body.put("currency", c.currency());
        body.put("channel", c.channel().name());
        body.put("card", card);
        body.put("requestedAt", c.requestedAt().toString());
        return post(url + "/internal/authorizations", c.transactionId(), c.transactionId(), body, AuthResult.class);
    }

    @Override
    public AuthResult otp(String url, UUID id, String otp) {
        return post(url + "/internal/authorizations/" + id + "/otp", id, id, Map.of("otp", otp), AuthResult.class);
    }

    @Override
    public Instant capture(String url, UUID id, long amountCents) {
        return post(url + "/internal/captures/" + id, id, id, Map.of("amountCents", amountCents), Status.class)
                .updatedAt();
    }

    @Override
    public void reverse(String url, UUID id, String reason) {
        post(url + "/internal/reversals/" + id, id, id, Map.of("reason", reason), Status.class);
    }

    @Override
    public Instant refund(String url, UUID refundId, UUID id, long amountCents) {
        return post(url + "/internal/refunds", id, refundId,
                Map.of("refundId", refundId, "transactionId", id, "amountCents", amountCents), Refunded.class)
                .processedAt();
    }

    private <T> T post(String uri, UUID transactionId, UUID idempotencyKey, Object body, Class<T> type) {
        String correlation = MDC.get("correlationId");
        try {
            T answer = client.post().uri(uri)
                    .header("X-Internal-Token", token)
                    .header("X-Transaction-Id", transactionId.toString())
                    .header("Idempotency-Key", idempotencyKey.toString())
                    .header("X-Correlation-Id", correlation == null ? transactionId.toString() : correlation)
                    .body(body)
                    .retrieve()
                    .body(type);
            if (answer == null) {
                throw new IssuerException(Kind.UNKNOWN_OUTCOME);
            }
            return answer;
        } catch (HttpClientErrorException e) {
            throw new IssuerException(Kind.REJECTED, e.getStatusCode().value());
        } catch (ResourceAccessException e) {
            throw new IssuerException(neverSent(e.getCause()) ? Kind.NOT_SENT : Kind.UNKNOWN_OUTCOME);
        } catch (IllegalStateException | IllegalArgumentException e) {
            // Aucune instance de l'émetteur connue d'Eureka : rien n'est parti.
            throw new IssuerException(Kind.NOT_SENT);
        } catch (RestClientException e) {
            throw new IssuerException(Kind.UNKNOWN_OUTCOME);
        }
    }

    private static boolean neverSent(Throwable cause) {
        return cause instanceof ConnectException || cause instanceof UnknownHostException
                || (cause instanceof SocketTimeoutException && String.valueOf(cause.getMessage())
                        .toLowerCase().contains("connect"));
    }
}
