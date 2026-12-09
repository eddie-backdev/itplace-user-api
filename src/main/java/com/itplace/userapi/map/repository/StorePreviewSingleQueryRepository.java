package com.itplace.userapi.map.repository;

import com.itplace.userapi.benefit.entity.enums.Carrier;
import com.itplace.userapi.benefit.entity.enums.Grade;
import com.itplace.userapi.benefit.entity.enums.GradeConverter;
import com.itplace.userapi.benefit.entity.enums.MainCategory;
import com.itplace.userapi.benefit.entity.enums.MainCategoryConverter;
import com.itplace.userapi.benefit.entity.enums.MembershipOptionType;
import com.itplace.userapi.benefit.entity.enums.UsageType;
import com.itplace.userapi.benefit.entity.enums.UsageTypeConverter;
import com.itplace.userapi.benefit.repository.PartnerBenefitDirectRow;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import lombok.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** One result set with S store rows plus B benefit rows, never S times B rows. */
@Repository
public class StorePreviewSingleQueryRepository {
    private static final MainCategoryConverter MAIN_CATEGORY = new MainCategoryConverter();
    private static final UsageTypeConverter USAGE_TYPE = new UsageTypeConverter();
    private static final GradeConverter GRADE = new GradeConverter();
    // Apply the original top-N selection before numbering its limited store rows.
    // Benefit ordinals retain the source join stream: the existing assembler keeps the first duplicate tier.
    private static final String SQL = StorePreviewSql.VISIBLE_STORE + """
            , selected_stores AS MATERIALIZED (
                SELECT
            """ + StorePreviewSql.COLUMNS + ", numeric_latitude, numeric_longitude " + StorePreviewSql.FILTER
            + " ORDER BY " + StorePreviewSql.ORDER + " LIMIT :limit), " + """
            selected_partner AS MATERIALIZED (
                SELECT DISTINCT "partnerId" FROM selected_stores
            )
            SELECT 0 AS row_kind,
            """ + "ROW_NUMBER() OVER (ORDER BY " + StorePreviewSql.ORDER + ") AS row_ordinal, "
            + StorePreviewSql.COLUMNS + """
                 , NULL::bigint AS benefit_id, NULL::boolean AS benefit_active,
                   NULL::text AS benefit_name, NULL::text AS main_category,
                   NULL::bigint AS benefit_partner_id, NULL::text AS benefit_partner_name,
                   NULL::bigint AS policy_id, NULL::boolean AS policy_active,
                   NULL::text AS carrier_benefit_name, NULL::text AS membership_option_type,
                   NULL::text AS source_option_label, NULL::text AS usage_type,
                   NULL::bigint AS tier_id, NULL::text AS carrier, NULL::text AS grade, NULL::text AS context
            FROM selected_stores
            UNION ALL
            SELECT 1, ROW_NUMBER() OVER (),
                   NULL::bigint, NULL::bigint, NULL::text, NULL::text, NULL::text, NULL::text,
                   NULL::text, NULL::double precision, NULL::double precision,
                   NULL::text, NULL::text, NULL::text, NULL::text, NULL::boolean,
                   b.benefitId, b.active, b.benefitName, b.mainCategory,
                   p.partnerId, p.partnerName,
                   policy.benefitCarrierPolicyId, policy.active, policy.carrierBenefitName,
                   policy.membershipOptionType, policy.sourceOptionLabel, policy.usageType,
                   tier.carrierTierBenefitId, policy.carrier, tier.grade, tier.context
            FROM benefit b
            JOIN partner p ON p.partnerId = b.partnerId
            LEFT JOIN benefitCarrierPolicy policy ON policy.benefitId = b.benefitId
                  AND policy.active IS DISTINCT FROM false
            LEFT JOIN carrierTierBenefit tier ON tier.benefitCarrierPolicyId = policy.benefitCarrierPolicyId
            WHERE b.active IS DISTINCT FROM false
              AND p.partnerId IN (SELECT "partnerId" FROM selected_partner)
            ORDER BY row_kind, row_ordinal
            """;

    private static final String SNAPSHOT_SQL = StorePreviewSql.VISIBLE_STORE + """
            , selected_stores AS MATERIALIZED (
                SELECT
            """ + StorePreviewSql.COLUMNS + ", numeric_latitude, numeric_longitude " + StorePreviewSql.FILTER
            + " ORDER BY " + StorePreviewSql.ORDER + " LIMIT :limit), " + """
            selected_partner AS MATERIALIZED (SELECT DISTINCT "partnerId" FROM selected_stores)
            SELECT 0 AS row_kind,
            """ + "ROW_NUMBER() OVER (ORDER BY " + StorePreviewSql.ORDER + ") AS row_ordinal, "
            + StorePreviewSql.COLUMNS + """
                , NULL::bigint AS payload_partner_id, NULL::text AS payload
            FROM selected_stores
            UNION ALL
            SELECT 1, ROW_NUMBER() OVER (ORDER BY sp."partnerId"),
                   NULL::bigint, NULL::bigint, NULL::text, NULL::text, NULL::text, NULL::text,
                   NULL::text, NULL::double precision, NULL::double precision,
                   NULL::text, NULL::text, NULL::text, NULL::text, NULL::boolean,
                   sp."partnerId", payload.payload
            FROM selected_partner sp
            LEFT JOIN partner_benefit_payload payload ON payload.partner_id = sp."partnerId"
            ORDER BY row_kind, row_ordinal
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public StorePreviewSingleQueryRepository(DataSource dataSource) {
        this.jdbc = new NamedParameterJdbcTemplate(dataSource);
    }

    public RawLookup findInView(double minLat, double maxLat, double minLng, double maxLng,
                                double centerLat, double centerLng, String category, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("minLat", minLat).addValue("maxLat", maxLat)
                .addValue("minLng", minLng).addValue("maxLng", maxLng)
                .addValue("centerLat", centerLat).addValue("centerLng", centerLng)
                .addValue("category", category, Types.VARCHAR).addValue("limit", limit);
        return jdbc.query(SQL, params, resultSet -> {
            List<Object[]> stores = new ArrayList<>();
            List<PartnerBenefitDirectRow> benefits = new ArrayList<>();
            while (resultSet.next()) {
                if (resultSet.getInt(1) == 0) {
                    Object[] store = new Object[14];
                    for (int i = 0; i < store.length; i++) store[i] = resultSet.getObject(i + 3);
                    stores.add(store);
                } else {
                    benefits.add(readBenefit(resultSet));
                }
            }
            return new RawLookup(stores, benefits);
        });
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true, timeout = 5)
    public SnapshotLookup findInViewWithSnapshots(double minLat, double maxLat, double minLng, double maxLng,
            double centerLat, double centerLng, String category, int limit) {
        var params = new MapSqlParameterSource()
                .addValue("minLat", minLat).addValue("maxLat", maxLat)
                .addValue("minLng", minLng).addValue("maxLng", maxLng)
                .addValue("centerLat", centerLat).addValue("centerLng", centerLng)
                .addValue("category", category, Types.VARCHAR).addValue("limit", limit);
        return jdbc.query(SNAPSHOT_SQL, params, rows -> {
            List<Object[]> stores = new ArrayList<>();
            java.util.Map<Long, String> payloads = new java.util.LinkedHashMap<>();
            while (rows.next()) {
                if (rows.getInt(1) == 0) {
                    Object[] store = new Object[14];
                    for (int i = 0; i < store.length; i++) store[i] = rows.getObject(i + 3);
                    stores.add(store);
                } else {
                    payloads.put(rows.getLong(17), rows.getString(18));
                }
            }
            return new SnapshotLookup(stores, payloads);
        });
    }

    public record SnapshotLookup(List<Object[]> stores, java.util.Map<Long, String> payloads) {}

    public record RawLookup(List<Object[]> stores, List<PartnerBenefitDirectRow> benefits) {}

    private static DirectRow readBenefit(ResultSet row) throws SQLException {
        return new DirectRow(row.getObject(17, Long.class), row.getObject(18, Boolean.class), row.getString(19),
                MAIN_CATEGORY.convertToEntityAttribute(row.getString(20)), row.getObject(21, Long.class),
                row.getString(22), row.getObject(23, Long.class), row.getObject(24, Boolean.class), row.getString(25),
                enumValue(MembershipOptionType.class, row.getString(26)), row.getString(27),
                USAGE_TYPE.convertToEntityAttribute(row.getString(28)), row.getObject(29, Long.class),
                enumValue(Carrier.class, row.getString(30)), GRADE.convertToEntityAttribute(row.getString(31)),
                row.getString(32));
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, String value) {
        return value == null ? null : Enum.valueOf(type, value);
    }

    @Value
    private static class DirectRow implements PartnerBenefitDirectRow {
        Long benefitId;
        Boolean benefitActive;
        String benefitName;
        MainCategory mainCategory;
        Long partnerId;
        String partnerName;
        Long policyId;
        Boolean policyActive;
        String carrierBenefitName;
        MembershipOptionType membershipOptionType;
        String sourceOptionLabel;
        UsageType usageType;
        Long tierId;
        Carrier carrier;
        Grade grade;
        String context;
    }
}
