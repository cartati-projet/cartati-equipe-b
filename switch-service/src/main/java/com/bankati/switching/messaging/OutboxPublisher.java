package com.bankati.switching.messaging;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.bankati.switching.persistence.OperationEntity;
import com.bankati.switching.persistence.Repositories;

/** Publie au moins une fois : clearing-service dédoublonne. RabbitMQ en panne = les lignes attendent. */
@Component
@ConditionalOnProperty(name = "switch.publisher.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

    private final Repositories.Outbox outbox;
    private final RabbitTemplate rabbit;
    private final Clock clock;

    public OutboxPublisher(Repositories.Outbox outbox, RabbitTemplate rabbit, Clock clock) {
        this.outbox = outbox;
        this.rabbit = rabbit;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${switch.publisher.interval-ms:2000}")
    public void publish() {
        for (OperationEntity row : outbox.findTop100ByPublishedAtIsNullOrderById()) {
            try {
                rabbit.invoke(channel -> {
                    channel.convertAndSend(Messaging.EXCHANGE, Messaging.ROUTING_KEY, row.toDomain());
                    channel.waitForConfirmsOrDie(5000);
                    return null;
                });
            } catch (AmqpException e) {
                log.warn("RabbitMQ indisponible, nouvel essai plus tard : {}", e.getClass().getSimpleName());
                return;
            }
            row.published(clock.instant());
            outbox.save(row);
        }
    }
}
