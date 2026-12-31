package com.bankati.switching.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.bankati.switching.core.SwitchEngine;

/** Relance les annulations, captures et remboursements en attente. */
@Component
@ConditionalOnProperty(name = "switch.jobs.enabled", havingValue = "true", matchIfMissing = true)
public class RecoveryJob {

    private final SwitchEngine engine;

    public RecoveryJob(SwitchEngine engine) {
        this.engine = engine;
    }

    @Scheduled(fixedDelayString = "${switch.jobs.interval-ms:1000}")
    public void run() {
        engine.recover();
    }
}
