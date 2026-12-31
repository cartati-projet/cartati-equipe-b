package com.bankati.clearing.core;

import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Ce qui déclenche le service : les événements du switch et l'horloge. */
@Component
public class ClearingTriggers {

    private final ClearingService service;

    public ClearingTriggers(ClearingService service) {
        this.service = service;
    }

    @RabbitListener(queues = "clearing.transaction-journaled")
    public void onJournaled(ClearingFile.Item item) {
        service.record(item);
    }

    @Scheduled(cron = "${clearing.cron}", zone = "UTC")
    public void endOfDay() {
        service.closeYesterday();
    }

    @Scheduled(fixedDelayString = "${clearing.retry-ms:120000}", initialDelayString = "${clearing.retry-ms:120000}")
    public void retry() {
        service.retryUnsent();
    }
}
