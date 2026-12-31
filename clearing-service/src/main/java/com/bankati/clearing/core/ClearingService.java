package com.bankati.clearing.core;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Constitue le lot d'un jour UTC et l'envoie à la réconciliation. Un lot contient TOUTES les opérations du jour,
 * car la réconciliation le compare au journal complet de ce jour. Rien n'a changé = même lot renvoyé.
 */
@Service
public class ClearingService {

    private static final Logger log = LoggerFactory.getLogger(ClearingService.class);
    private static final int MAX_ATTEMPTS = 30;

    private final Repositories.Items items;
    private final Repositories.Batches batches;
    private final RestClient client;
    private final String token;
    private final String switchUrl;
    private final String reconciliationUrl;
    private final Clock clock;

    public ClearingService(Repositories.Items items, Repositories.Batches batches, RestClient.Builder builder,
                           @Value("${clearing.internal-token}") String token,
                           @Value("${clearing.switch-url}") String switchUrl,
                           @Value("${clearing.reconciliation-url}") String reconciliationUrl, Clock clock) {
        this.items = items;
        this.batches = batches;
        this.client = builder.build();
        this.token = token;
        this.switchUrl = switchUrl;
        this.reconciliationUrl = reconciliationUrl;
        this.clock = clock;
    }

    /** Un événement peut arriver deux fois : la contrainte d'unicité ne garde qu'une ligne. */
    public void record(ClearingFile.Item item) {
        if (items.existsByOperationIdAndType(item.operationId(), item.type())) {
            return;
        }
        try {
            items.saveAndFlush(ItemEntity.from(item));
        } catch (DataIntegrityViolationException e) {
            if (!items.existsByOperationIdAndType(item.operationId(), item.type())) {
                throw e;
            }
        }
    }

    public synchronized BatchEntity generate(LocalDate date) {
        catchUp(date);
        ClearingFile file = ClearingFile.of(items.findByBusinessDate(date).stream().map(ItemEntity::toItem).toList());
        BatchEntity batch = batches.findFirstByBusinessDateOrderByGeneratedAtDesc(date)
                .filter(previous -> previous.getSha256().equals(file.sha256()))
                .orElseGet(() -> batches.save(BatchEntity.create(date, file, clock.instant())));
        return send(batch);
    }

    /** Récupère auprès du switch les événements qui ne seraient pas (encore) arrivés par RabbitMQ. */
    private void catchUp(LocalDate date) {
        try {
            List<ClearingFile.Item> fromSwitch = client.get()
                    .uri(switchUrl + "/internal/clearing-operations?date={date}", date)
                    .header("X-Internal-Token", token)
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<ClearingFile.Item>>() { });
            if (fromSwitch != null) {
                fromSwitch.forEach(this::record);
            }
        } catch (RestClientException | IllegalStateException | IllegalArgumentException e) {
            log.warn("Rattrapage impossible, le lot utilise les événements reçus : {}", e.getClass().getSimpleName());
        }
    }

    private BatchEntity send(BatchEntity batch) {
        ClearingFile file = batch.file();
        HttpHeaders json = new HttpHeaders();
        json.setContentType(MediaType.APPLICATION_JSON);
        MultiValueMap<String, Object> parts = new LinkedMultiValueMap<>();
        parts.add("metadata", new HttpEntity<>(
                file.metadataJson(batch.getBatchId(), batch.getBusinessDate(), batch.getGeneratedAt()), json));
        parts.add("file", new ByteArrayResource(file.content()) {
            @Override
            public String getFilename() {
                return "clearing-" + batch.getBusinessDate() + ".csv";
            }
        });
        try {
            client.post().uri(reconciliationUrl + "/internal/clearing-files")
                    .header("X-Internal-Token", token)
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(parts)
                    .retrieve()
                    .toBodilessEntity();
            batch.sent(clock.instant());
            log.info("Lot {} envoyé : {} lignes", batch.getBatchId(), batch.getItemCount());
        } catch (RestClientException | IllegalStateException | IllegalArgumentException e) {
            batch.failed(e.getClass().getSimpleName());
            log.warn("Envoi du lot {} impossible : {}", batch.getBatchId(), e.getClass().getSimpleName());
        }
        return batches.save(batch);
    }

    public synchronized void retryUnsent() {
        batches.findByStatusNotAndAttemptsLessThan(BatchEntity.Status.SENT, MAX_ATTEMPTS).forEach(this::send);
    }

    /** Fin de journée : le jour qui vient de se terminer en UTC. */
    public void closeYesterday() {
        generate(LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC).minusDays(1));
    }

    public List<BatchEntity> list() {
        return batches.findAllByOrderByGeneratedAtDesc();
    }

    public java.util.Optional<BatchEntity> find(UUID id) {
        return batches.findById(id);
    }
}
