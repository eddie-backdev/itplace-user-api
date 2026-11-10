# 지도 혜택 캐시: 높은 동시성 로컬 부하 비교

## 요약

동일한 frozen JAR와 3개 고정 지도 입력에서 warm Redis 캐시와 최적 비캐시 단일 SQL 경로를 비교했다. concurrency 10, 30, 100에서 pool8을 사용했고, 추가로 concurrency100에서 pool24를 양쪽 PG datasource에 똑같이 설정했다. 각 조건은 `cached → single → single → cached` 순서로 2회씩 측정했다. 매 trial은 15초 warmup 뒤 60초 측정이었다. 총 16회에서 warmup과 측정 모두 오류·timeout 0, `issued == completed`였다.

이 고정 local load에서는 cached가 모든 조건에서 TPS를 높이고 p95를 낮췄다. 이전 4-concurrency fixed-load baseline의 매장 5개 small 입력에서는 single p50/p95가 약간 낮았지만, 이번 load set에 small/medium/dense를 1/3씩 섞은 조건에서는 cached가 우세했다. PostgreSQL 컨테이너 누적 CPU도 완료 요청당 cached가 적었다. 이는 특정 단일 호스트의 closed-loop 부하 비교이지 운영 용량, 실제 user count, mixed production workload, open-loop 고정 RPS SLO의 결과가 아니다.

## 조건별 결과

표의 중앙값은 같은 조건 2개 trial 기준이고 범위도 함께 적었다. p99는 100-concurrency, pool24 조건에서 cached의 두 trial 모두 238.535ms인 점처럼 mode별 tail 차이가 일관되지 않아 trial별 상세표도 아래에 남겼다. PG CPU는 요청당 cgroup 사용량 중앙값이며 범위는 두 trial이다.

| Concurrency / PG pool | Mode | TPS median [range] | p95 ms median [range] | p99 ms median [range] | PG CPU µs/request median [range] |
|---|---|---:|---:|---:|---:|
| 10 / 8 | cached | 2,098.9 [2,066.7–2,131.1] | 8.814 [8.594–9.033] | 10.542 [10.280–10.804] | 1,372 [1,335–1,409] |
| 10 / 8 | single | 1,391.4 [1,381.3–1,401.5] | 14.491 [14.419–14.563] | 17.419 [17.419–17.419] | 2,747 [2,734–2,760] |
| 30 / 8 | cached | 2,282.1 [2,270.3–2,293.9] | 19.826 [19.628–20.023] | 23.832 [23.713–23.950] | 1,737 [1,728–1,746] |
| 30 / 8 | single | 1,388.1 [1,378.3–1,397.9] | 31.024 [30.715–31.332] | 37.665 [37.478–37.853] | 2,851 [2,828–2,873] |
| 100 / 8 | cached | 2,247.5 [2,242.5–2,252.5] | 57.206 [56.921–57.490] | 86.023 [85.595–86.451] | 1,731 [1,705–1,757] |
| 100 / 8 | single | 1,372.8 [1,366.9–1,378.6] | 85.600 [84.748–86.451] | 139.379 [139.379–139.379] | 2,869 [2,850–2,889] |
| 100 / 24 | cached | 2,436.7 [2,429.1–2,444.2] | 61.332 [61.027–61.637] | 238.535 [238.535–238.535] | 2,653 [2,631–2,674] |
| 100 / 24 | single | 1,608.8 [1,607.7–1,609.9] | 98.395 [97.415–99.374] | 184.197 [180.532–187.862] | 4,918 [4,904–4,931] |

Pool24 raised throughput for both modes relative to pool8 at concurrency100, but p95, p99, and PG CPU/request also rose. Cached remained faster at both pool sizes; this sensitivity check does not establish that pool8 is universally optimal or that DB tuning is complete. At pool24 cached p99 was 238.535ms, 29.5% higher than single's median p99 of 184.197ms. No profile was collected to attribute this tail; do not infer that cached always improves p99 or assign a cause.

Across the fixed corpus mix, cached TPS exceeded single by about 51% at concurrency10, 64% at concurrency30, 64% at concurrency100/pool8, and 51% at concurrency100/pool24. PG container CPU/request was about 50%, 39%, 40%, and 46% lower respectively. The existing store SQL still performs its active-benefit eligibility check in both modes. The cache avoids the per-request benefit policy/tier join and benefit response normalization/assembly work. These aggregate measurements do not isolate a cause to any specific field or code component.

### Trial measurements

These are the individual 60-second measurement results. `response GB` is completed body bytes divided by decimal 1e9. No failed or timed-out request was dropped from the table.

| C / pool | Trial | Mode | Completed | Mean ms | p50 ms | p95 ms | p99 ms | Max ms | TPS | PG CPU µs/request | Response GB | Errors / timeouts |
|---|---:|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 10 / 8 | 1 | cached | 127,877 | 4.677 | 3.877 | 8.594 | 10.280 | 23.435 | 2,131.10 | 1,335.50 | 14.924 | 0 / 0 |
| 10 / 8 | 2 | single | 84,105 | 7.118 | 5.438 | 14.419 | 17.419 | 34.320 | 1,401.52 | 2,733.91 | 9.815 | 0 / 0 |
| 10 / 8 | 3 | single | 82,889 | 7.222 | 5.547 | 14.563 | 17.419 | 34.850 | 1,381.26 | 2,759.81 | 9.673 | 0 / 0 |
| 10 / 8 | 4 | cached | 124,020 | 4.823 | 3.916 | 9.033 | 10.804 | 26.415 | 2,066.74 | 1,409.17 | 14.473 | 0 / 0 |
| 30 / 8 | 1 | cached | 137,666 | 13.057 | 12.544 | 19.628 | 23.713 | 39.477 | 2,293.95 | 1,728.20 | 16.066 | 0 / 0 |
| 30 / 8 | 2 | single | 83,909 | 21.438 | 20.223 | 30.715 | 37.478 | 63.869 | 1,397.89 | 2,828.41 | 9.793 | 0 / 0 |
| 30 / 8 | 3 | single | 82,728 | 21.744 | 20.630 | 31.332 | 37.853 | 70.321 | 1,378.29 | 2,872.61 | 9.655 | 0 / 0 |
| 30 / 8 | 4 | cached | 136,251 | 13.193 | 12.669 | 20.023 | 23.950 | 40.435 | 2,270.30 | 1,745.85 | 15.901 | 0 / 0 |
| 100 / 8 | 1 | cached | 135,241 | 44.361 | 44.385 | 57.490 | 85.595 | 180.285 | 2,252.49 | 1,757.38 | 15.783 | 0 / 0 |
| 100 / 8 | 2 | single | 82,112 | 73.094 | 72.998 | 86.451 | 139.379 | 262.522 | 1,366.87 | 2,888.66 | 9.583 | 0 / 0 |
| 100 / 8 | 3 | single | 82,818 | 72.471 | 72.275 | 84.748 | 139.379 | 334.649 | 1,378.64 | 2,849.62 | 9.665 | 0 / 0 |
| 100 / 8 | 4 | cached | 134,637 | 44.561 | 44.829 | 56.921 | 86.451 | 165.389 | 2,242.45 | 1,705.24 | 15.712 | 0 / 0 |
| 100 / 24 | 1 | cached | 146,742 | 40.851 | 36.376 | 61.637 | 238.535 | 652.951 | 2,444.21 | 2,631.00 | 17.125 | 0 / 0 |
| 100 / 24 | 2 | single | 96,760 | 61.988 | 57.490 | 97.415 | 187.862 | 665.866 | 1,607.73 | 4,931.36 | 11.292 | 0 / 0 |
| 100 / 24 | 3 | single | 96,691 | 62.017 | 57.490 | 99.374 | 180.532 | 683.821 | 1,609.89 | 4,904.22 | 11.284 | 0 / 0 |
| 100 / 24 | 4 | cached | 146,208 | 41.007 | 36.376 | 61.027 | 238.535 | 633.941 | 2,429.14 | 2,674.47 | 17.063 | 0 / 0 |

Warmup completed/issued/error counts and measurement counts are in each raw runner JSON. For all 16 trials, warmup and measurement each had `issued == completed`, errors 0 and timeouts 0. Throughput × mean latency / 1,000 was near the configured concurrency (10, 30 or 100), as expected for this closed-loop runner. That consistency check does not turn concurrency into a count of real users.

## DB, cache, and parity evidence

The single path uses the same frozen JAR as cached, with `app.map.store-preview-single-query-enabled=true`; cached uses the flag explicitly false. The JAR trace established one tagged store+benefit SQL statement in one read-only transaction and no Redis command for single. Warm cached performs one store SQL transaction and one Redis MGET per request. The trace and code verification are separate from these timed runs; SQL/JDBC transaction logging was off during timing.

The runner performs one small readiness request before the per-trial DB/Redis `stats_before` snapshot. It then runs all three corpus entries during 15-second warmup and 60-second measurement. Redis snapshots contain warmup+measurement counter deltas, not a boundary snapshot between those phases. For cached modes, MGET delta equaled warmup+measurement completed requests. The first c10/p8 cached trial recorded 729 Redis keyspace misses across that combined interval; subsequent cached trials recorded 0. These are not separately timed cold-cache trials, and the aggregate does not identify which misses happened during warmup versus measurement. No Redis flush was performed.

A postflight check ran after the `stats_after` snapshot and before stopping the API for each c100/p8 and c100/p24 trial. It saved response bodies only under `/tmp`, and repository evidence retains timestamp-excluded strict hashes, hashes normalizing only `tierBenefit` arrays, and store/partner ID sequences. In the three cached↔single comparisons per pool, all 3 routes returned HTTP 200; store IDs, store→partner IDs, partner ID sequences, and tier-order-normalized body hashes matched. Strict hashes differed where tierBenefit array order differed. The postflight request and body handling were outside the timed window and cgroup measurement snapshots. This also checked the single query after sustained execution where a JDBC prepared statement may use a generic plan; no content/benefit-ID difference was observed.

The three fixed request paths used the same center and 0.01°, 0.02°, 0.05° square widths, with one corpus entry per size: 5/4, 46/15 and 606/78 stores/partners. No schema or source data was modified. The existing isolated 2026-11-02 backup was used; original development services and production were not accessed.

## CPU counter method and limits

For each trial, PG/Redis cgroup `cpu.stat:usage_usec` before/after deltas were divided by that trial's `warmup.completed + measurement.completed`. The cgroup counter interval spans warmup, measurement, and final response drain; the request denominator is all completed warmup and measurement requests, including drained responses. Container usage is cumulative for all processes in each container, not a PostgreSQL backend-only or Redis command profiler. DB/Redis snapshot commands add a small amount of measurement overhead. Cgroup metadata showed `cpu.max=max 100000`, cpuset `0-11`, and `memory.max=max` for both test containers. No `pg_stat_activity` wait sampler was used, to avoid adding a separate periodic DB workload.

## Runner and reproduction

The runner uses Java 11.0.32, has 12 available processors and a 24-thread executor. Its `concurrency` option controls outstanding asynchronous closed-loop requests; it is not a fixed-rate arrival generator or simulated-human load. API runtime is Java 17.0.20. Both `PG_SOURCE_MAX_POOL_SIZE` and `PG_REPLICA_MAX_POOL_SIZE` were set to the value named in each output directory; other API/data settings, JAR and corpus were held fixed. DB pools were 8 for C10/C30/C100-p8, then 24 for both C100-p24 modes.

```sh
python3 scripts/benchmarks/run-benefit-source-benchmark.py \
  --jar build/libs/application.jar \
  --runner-java-home /path/to/jdk-11 \
  --output docs/performance/evidence/benefit-load-2026-11-10/c100-p8 \
  --modes cached,single,single,cached \
  --concurrency 100 --db-pool-size 8 --warmup 15 --duration 60 \
  --postflight-check
```

Outputs for all four conditions live under [evidence](evidence/benefit-load-2026-11-10/): raw runner JSON, DB/Redis snapshots, cgroup limits, mode properties, source/JAR/corpus hashes, and postflight parity summaries. Private postflight response bodies and per-mode API logs are outside the repository under `/tmp/itplace-benefit-benchmark/`.

The API artifact SHA-256 for all trials is `65defdd46bc1289a5d7aa3bf355ddbac1f4af06122adb79151ac491fd3eb6d8b`. It was built on branch `perf/benefit-db-direct-20261110` from source commit `37d1544` plus the frozen working-tree changes already present at measurement time. That JAR includes modified/untracked source beyond the commit; the commit alone is not a complete clean-checkout reproduction. No application source, schema, or production service was changed for this load exercise.

Single's JDBC fetch and pure DTO assembly stay inside its read-only transaction. That may extend connection checkout time; its duration and contribution to these comparisons were not measured. This result supports keeping an optional benefit cache for the observed repeated-query/high-concurrency conditions, with invalidation, freshness, fallback, and operational costs still part of the decision. It does not show that Redis is mandatory for small one-shot reads, prove maximum server capacity, or show that the rest of the database workload is protected under real mixed production traffic.
