package com.itplace.userapi.common.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.nio.charset.StandardCharsets;

import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.metrics.cache.RedisCacheMetrics;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.cache.RedisCache;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisStringCommands;

class CacheConfigTest {

    @Test
    void typedBenefitSerializerReadsExistingValuesAndKeepsRollbackCompatibleBytes() {
        var manager = (RedisCacheManager) new CacheConfig().cacheManager(mock(RedisConnectionFactory.class), org.springframework.data.redis.cache.CacheStatisticsCollector.create());
        manager.afterPropertiesSet();
        var typed = manager.getCacheConfigurations().get("partner-benefits-v5").getValueSerializationPair();
        // 다른 캐시에 유지된 generic serializer가 기존 혜택 캐시 형식이다.
        var legacy = manager.getCacheConfigurations().get("map-store-clusters-v2").getValueSerializationPair();
        var tiers = new java.util.ArrayList<>(java.util.List.of(
                com.itplace.userapi.map.dto.response.TierBenefitDto.builder().benefitId(7L).context("현장 할인").build()));
        var populated = new java.util.ArrayList<>(java.util.List.of(new com.itplace.userapi.map.dto.BenefitCacheDto(
                7L,"혜택",com.itplace.userapi.benefit.entity.enums.UsageType.OFFLINE,null,tiers)));
        for (var value : java.util.List.of(populated,new java.util.ArrayList<>())) {
            assertThat(typed.read(legacy.write(value))).usingRecursiveComparison().isEqualTo(value);
            assertThat(legacy.read(typed.write(value))).usingRecursiveComparison().isEqualTo(value);
            assertThat(typed.write(value)).isEqualTo(legacy.write(value));
        }
    }

    @Test
    void cachesAreRegisteredWithStatisticsAndPurposeSpecificTtl() {
        RedisConnectionFactory connectionFactory = mock(RedisConnectionFactory.class);
        RedisConnection connection = mock(RedisConnection.class);
        RedisStringCommands stringCommands = mock(RedisStringCommands.class);
        when(connectionFactory.getConnection()).thenReturn(connection);
        when(connection.stringCommands()).thenReturn(stringCommands);
        when(stringCommands.get(any(byte[].class))).thenReturn(null);

        CacheManager cacheManager = new CacheConfig().cacheManager(connectionFactory, org.springframework.data.redis.cache.CacheStatisticsCollector.create());
        ((RedisCacheManager) cacheManager).afterPropertiesSet();

        assertThat(cacheManager.getCacheNames()).contains("partner-benefits-v5", "map-store-clusters-v2");
        RedisCacheManager redisCacheManager = (RedisCacheManager) cacheManager;
        assertThat(redisCacheManager.getCacheConfigurations().get("partner-benefits-v5").getTtlFunction()
                .getTimeToLive(1L, java.util.List.of())).isEqualTo(Duration.ofDays(7));
        var temporaryEvent = new com.itplace.userapi.map.dto.BenefitCacheDto(
                8L, "행사 혜택", "행사 혜택", null, null,
                com.itplace.userapi.benefit.entity.enums.UsageType.OFFLINE, null, java.util.List.of(),
                Instant.now().plusSeconds(30));
        Duration eventTtl = redisCacheManager.getCacheConfigurations().get("partner-benefits-v5")
                .getTtlFunction().getTimeToLive(2L, java.util.List.of(temporaryEvent));
        assertThat(eventTtl).isPositive().isLessThan(Duration.ofSeconds(30));
        String json = StandardCharsets.UTF_8.decode(redisCacheManager.getCacheConfigurations().get("partner-benefits-v5")
                .getValueSerializationPair().write(java.util.List.of(temporaryEvent))).toString();
        assertThat(json)
                .doesNotContain("cacheExpiresAt");
        assertThat(redisCacheManager.getCacheConfigurations().get("map-store-clusters-v2").getTtl())
                .isEqualTo(Duration.ofMinutes(1));
        RedisCache cache = (RedisCache) cacheManager.getCache("partner-benefits-v5");
        assertThat(cache).isNotNull();
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        meterRegistry.config().meterFilter(new CacheConfig().redisCachePendingCounterFilter());
        new RedisCacheMetrics(cache, Tags.of("cache.manager", "cache")).bindTo(meterRegistry);

        cache.get(1L);

        assertThat(cache.getStatistics().getGets()).isEqualTo(1);
        assertThat(cache.getStatistics().getMisses()).isEqualTo(1);
        assertThat(meterRegistry.get("cache.gets")
                .tags("cache", "partner-benefits-v5", "result", "miss")
                .functionCounter()
                .count()).isEqualTo(1);
        assertThat(meterRegistry.find("cache.gets")
                .tags("cache", "partner-benefits-v5", "result", "pending")
                .meter()).isNull();
    }
}
