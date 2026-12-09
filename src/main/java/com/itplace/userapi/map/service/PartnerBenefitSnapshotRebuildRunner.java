package com.itplace.userapi.map.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class PartnerBenefitSnapshotRebuildRunner implements ApplicationRunner {
    private final PartnerBenefitSnapshotStore snapshotStore;
    @Value("${app.map.partner-benefit-snapshot-rebuild:false}")
    private boolean rebuild;
    @Value("${app.map.partner-benefit-snapshot-prewarm-redis:false}")
    private boolean prewarmRedis;

    @Override
    public void run(ApplicationArguments args) {
        if (rebuild) {
            long start = System.nanoTime();
            var stats = snapshotStore.rebuild();
            log.info("partner benefit snapshot rebuilt rows={} bytes={} sha256={} elapsedMs={}",
                    stats.rows(), stats.bytes(), stats.checksum(), (System.nanoTime() - start) / 1_000_000);
        }
        if (prewarmRedis) log.info("partner benefit snapshot Redis prewarm rows={}", snapshotStore.prewarmRedis());
    }
}
