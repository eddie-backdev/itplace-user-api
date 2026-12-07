CREATE FUNCTION kt_event_period(source_line TEXT) RETURNS DATERANGE
LANGUAGE plpgsql IMMUTABLE AS $$
DECLARE
    matches TEXT[];
    starts_on DATE;
    ends_on DATE;
    detected_period DATERANGE;
    period_count INTEGER := 0;
BEGIN
    FOR matches IN SELECT regexp_matches(source_line,
        '기간\s*[:：]?\s*([0-9]{4})\.([0-9]{1,2})\.([0-9]{1,2})[^~]{0,20}~[^0-9]{0,20}([0-9]{4})\.([0-9]{1,2})\.([0-9]{1,2})', 'g') LOOP
        starts_on := make_date(matches[1]::INTEGER, matches[2]::INTEGER, matches[3]::INTEGER);
        ends_on := make_date(matches[4]::INTEGER, matches[5]::INTEGER, matches[6]::INTEGER);
        IF ends_on < starts_on THEN
            RETURN NULL;
        END IF;
        IF detected_period IS NOT NULL AND detected_period <> daterange(starts_on, ends_on + 1, '[)') THEN
            RETURN NULL;
        END IF;
        detected_period := daterange(starts_on, ends_on + 1, '[)');
        period_count := period_count + 1;
    END LOOP;
    RETURN CASE WHEN period_count > 0 THEN detected_period ELSE NULL END;
EXCEPTION WHEN datetime_field_overflow OR invalid_text_representation THEN
    RETURN NULL;
END;
$$;

CREATE FUNCTION kt_event_valid_through(event_carrier TEXT, event_category TEXT, event_conditions JSONB)
RETURNS DATE
LANGUAGE plpgsql IMMUTABLE AS $$
DECLARE
    event_offer JSONB;
    availability_lines JSONB;
    distinct_periods BIGINT;
    offer_valid_through DATE;
    last_valid_through DATE;
BEGIN
    IF event_carrier IS DISTINCT FROM 'KT'
       OR jsonb_typeof(event_conditions->'offers') IS DISTINCT FROM 'array' THEN
        RETURN NULL;
    END IF;
    IF jsonb_array_length(event_conditions->'offers') = 0 THEN
        RETURN NULL;
    END IF;

    FOR event_offer IN SELECT value FROM jsonb_array_elements(event_conditions->'offers') LOOP
        IF regexp_replace(lower(concat_ws(' ', event_category, event_offer->>'title', event_offer->>'sourceText')),
                          '[[:space:][:punct:]·]', '', 'g') NOT LIKE '%달달혜택%' THEN
            RETURN NULL;
        END IF;
        availability_lines := CASE WHEN jsonb_typeof(event_offer->'availability') = 'array'
                                   THEN event_offer->'availability' ELSE '[]'::jsonb END;
        SELECT count(DISTINCT period), max(upper(period) - 1)
        INTO distinct_periods, offer_valid_through
        FROM (
            SELECT kt_event_period(line) AS period
            FROM jsonb_array_elements_text(availability_lines) availability(line)
        ) parsed
        WHERE period IS NOT NULL;
        IF distinct_periods <> 1 OR EXISTS (
            SELECT 1 FROM jsonb_array_elements_text(availability_lines) availability(line)
            WHERE line ~ '기간[[:space:]]*[:：]?[[:space:]]*[0-9]{4}[.][0-9]{1,2}[.][0-9]{1,2}'
              AND kt_event_period(line) IS NULL
        ) THEN
            RETURN NULL;
        END IF;
        last_valid_through := greatest(last_valid_through, offer_valid_through);
    END LOOP;
    RETURN last_valid_through;
END;
$$;

ALTER TABLE benefitCarrierPolicy
    ADD COLUMN kt_event_valid_through DATE GENERATED ALWAYS AS
        (kt_event_valid_through(carrier, sourceCategory, conditions)) STORED;

UPDATE benefitCarrierPolicy policy
SET active = FALSE
WHERE policy.carrier = 'KT'
  AND COALESCE(policy.active, TRUE) = TRUE
  AND policy.kt_event_valid_through < (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Seoul')::DATE;
