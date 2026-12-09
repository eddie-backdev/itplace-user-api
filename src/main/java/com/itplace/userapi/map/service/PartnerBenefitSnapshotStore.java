package com.itplace.userapi.map.service;

import com.itplace.userapi.map.dto.BenefitCacheDto;
import com.itplace.userapi.partner.repository.PartnerRepository;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.cache.RedisCache;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Experimental static-fixture payload storage; no automatic production refresh. */
@Service
@RequiredArgsConstructor
public class PartnerBenefitSnapshotStore {
    private final NamedParameterJdbcTemplate jdbc;
    private final CacheManager cacheManager;
    private final PartnerRepository partners;
    private final PartnerBenefitCacheService benefits;

    public Map<Long, List<BenefitCacheDto>> decode(Map<Long, String> payloads) {
        var serializer = serializer();
        Map<Long, List<BenefitCacheDto>> result = new LinkedHashMap<>();
        payloads.forEach((id, payload) -> {
            if (payload == null) throw new IllegalStateException("missing partner benefit snapshot: " + id);
            try {
                Object decoded = serializer.read(ByteBuffer.wrap(payload.getBytes(StandardCharsets.UTF_8)));
                if (!(decoded instanceof List<?> list) || list.stream().anyMatch(value -> !(value instanceof BenefitCacheDto))) {
                    throw new IllegalArgumentException("expected benefit list");
                }
                @SuppressWarnings("unchecked") List<BenefitCacheDto> value = (List<BenefitCacheDto>) decoded;
                result.put(id, value);
            } catch (RuntimeException failure) {
                throw new IllegalStateException("invalid partner benefit snapshot: " + id, failure);
            }
        });
        return result;
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public SnapshotStats rebuild() {
        List<Long> ids = partners.findAll().stream().map(partner -> partner.getPartnerId()).sorted().toList();
        return replace(ids, benefits.loadSnapshotSource(ids));
    }

    // Called inside rebuild's single source-routed transaction. Any failure rolls all writes back.
    SnapshotStats replace(List<Long> ids, Map<Long, List<BenefitCacheDto>> values) {
        var serializer = serializer();
        MessageDigest sha = sha256();
        long bytes = 0;
        Instant at = Instant.now();
        for (Long id : ids) {
            List<BenefitCacheDto> value = values.get(id);
            if (value == null) throw new IllegalStateException("snapshot source omitted partner " + id);
            ByteBuffer buffer = serializer.write(value);
            byte[] json = new byte[buffer.remaining()];
            buffer.get(json);
            jdbc.update("INSERT INTO partner_benefit_payload(partner_id,payload,updated_at) VALUES(:id,:payload,:at) "
                            + "ON CONFLICT(partner_id) DO UPDATE SET payload=EXCLUDED.payload,updated_at=EXCLUDED.updated_at",
                    new MapSqlParameterSource().addValue("id", id).addValue("payload", new String(json, StandardCharsets.UTF_8))
                            .addValue("at", Timestamp.from(at)));
            // Include row boundaries and IDs, so equal concatenations cannot mask row changes.
            sha.update((id + ":" + json.length + ":").getBytes(StandardCharsets.UTF_8));
            sha.update(json);
            bytes += json.length;
        }
        // A rebuild represents the full current partner set, including partners with empty benefit lists.
        if (ids.isEmpty()) jdbc.update("DELETE FROM partner_benefit_payload", Map.of());
        else jdbc.update("DELETE FROM partner_benefit_payload WHERE partner_id NOT IN (:ids)", Map.of("ids", ids));
        Integer count = jdbc.getJdbcTemplate().queryForObject("SELECT count(*) FROM partner_benefit_payload", Integer.class);
        if (count == null || count != ids.size()) throw new IllegalStateException("snapshot row count mismatch");
        return new SnapshotStats(count, bytes, HexFormat.of().formatHex(sha.digest()));
    }

    /** Optional fixture prewarm: values are read from the committed DB payloads and written by the same Redis cache. */
    @Transactional
    public int prewarmRedis() {
        Map<Long, String> payloads = new LinkedHashMap<>();
        jdbc.getJdbcTemplate().query("SELECT p.partnerId,payload.payload FROM partner p "
                        + "LEFT JOIN partner_benefit_payload payload ON payload.partner_id=p.partnerId ORDER BY p.partnerId",
                row -> { payloads.put(row.getLong(1), row.getString(2)); });
        var cache = cacheManager.getCache("partner-benefits-v3");
        var decoded = decode(payloads);
        decoded.forEach(cache::put);
        return decoded.size();
    }

    private SerializationPair<Object> serializer() {
        var cache = cacheManager.getCache("partner-benefits-v3");
        if (!(cache instanceof RedisCache redis)) throw new IllegalStateException("typed partner benefit serializer unavailable");
        return redis.getCacheConfiguration().getValueSerializationPair();
    }

    private static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException failure) { throw new IllegalStateException(failure); }
    }

    public record SnapshotStats(int rows, long bytes, String checksum) {}
}
