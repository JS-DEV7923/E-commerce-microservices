package com.ecommerce.order.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Component
public class SagaRecoveryScheduler {

    private static final Logger log = LoggerFactory.getLogger(SagaRecoveryScheduler.class);

    private final SagaRecoveryService recoveryService;
    private final long staleThresholdSeconds;

    public SagaRecoveryScheduler(
            SagaRecoveryService recoveryService,
            @Value("${saga.recovery.stale-threshold-seconds:60}") long staleThresholdSeconds) {

        this.recoveryService = recoveryService;
        this.staleThresholdSeconds = staleThresholdSeconds;
    }

    @Scheduled(fixedDelayString = "${saga.recovery.interval-ms:15000}")
    public void runRecovery() {

        LocalDateTime cutoff = LocalDateTime.now().minusSeconds(staleThresholdSeconds);

        log.info("Starting Saga recovery. Cutoff: {}", cutoff);

        recoveryService.recoverStaleWorkflows(cutoff);
    }
}