# 지도 미리보기 혜택 조회: Redis, 기존 direct, joined-read

## 결과

같은 frozen JAR·복원된 PostgreSQL/Redis·3개 고정 지도 입력으로 `cached → legacy → joined → joined → legacy → cached` 순서로 6회 측정했다. 모든 라운드 HTTP 오류는 0이었다. **joined-read는 트랜잭션 수를 줄였지만, 이 로컬 조건에서 legacy보다 빨라지지 않았다.** Warm Redis 경로가 처리량과 지연시간 모두에서 가장 나았다. 따라서 이 결과만으로 기본 경로를 바꾸지 않는다.

| # | 모드 | 설정 | 완료 / 오류 | TPS | 평균 ms | p50 ms | p95 ms | p99 ms |
|---:|---|---|---:|---:|---:|---:|---:|---:|
| 1 | cached | separate + cached | 36,268 / 0 | 1,208.82 | 3.302 | 2.453 | 6.974 | 7.937 |
| 2 | legacy | separate + direct | 17,029 / 0 | 567.47 | 7.038 | 4.157 | 15.004 | 16.086 |
| 3 | joined | joined-read + cached | 16,551 / 0 | 551.54 | 7.242 | 4.412 | 16.086 | 17.419 |
| 4 | joined | joined-read + cached | 16,510 / 0 | 550.14 | 7.260 | 4.457 | 16.086 | 17.419 |
| 5 | legacy | separate + direct | 16,995 / 0 | 566.33 | 7.052 | 4.116 | 15.004 | 16.247 |
| 6 | cached | separate + cached | 36,139 / 0 | 1,204.54 | 3.314 | 2.453 | 7.043 | 8.016 |

아래 요약은 모드별 두 실행 값의 중앙값이다. Percentile 열은 각 실행의 histogram percentile 중앙값이며 요청을 합친 pooled percentile이 아니다. TPS는 완료 요청을 drain 포함 시간으로 나눈 값이다.

| 모드 | TPS 중앙값 | 평균 ms 중앙값 | p50 ms | p95 ms | p99 ms |
|---|---:|---:|---:|---:|---:|
| cached | 1,206.68 | 3.308 | 2.453 | 7.009 | 7.976 |
| legacy | 566.90 | 7.045 | 4.136 | 15.004 | 16.167 |
| joined | 550.84 | 7.251 | 4.435 | 16.086 | 17.419 |

캐시의 TPS 중앙값은 joined-read의 약 2.19배였다. Joined-read는 legacy보다 TPS가 약 2.8% 낮고 p95가 약 7.2% 높았다. 트랜잭션 통합으로 인한 개선은 이 실험에서 관찰되지 않았다. CPU/SQL/Redis 구간별 프로파일링은 하지 않았으므로 차이의 원인을 특정하지 않는다.

| 입력군 | 매장 / 제휴처 | cached p50 / p95 / p99 ms | legacy p50 / p95 / p99 ms | joined p50 / p95 / p99 ms |
|---|---:|---:|---:|---:|
| small | 5 / 4 | 1.560 / 3.257 / 4.178 | 2.358 / 3.373 / 4.096 | 2.323 / 3.257 / 4.055 |
| medium | 46 / 15 | 1.913 / 3.652 / 4.283 | 4.116 / 5.888 / 6.668 | 4.435 / 6.251 / 6.974 |
| dense | 606 / 78 | 5.772 / 7.665 / 8.725 | 14.135 / 15.848 / 16.823 | 14.563 / 17.076 / 18.127 |

## SQL, transaction, 응답 검증

비시간 실제 HTTP trace는 PostgreSQL server statement/transaction records와 Hibernate/JpaTransactionManager 로그를 대조했다. PostgreSQL execute 기록으로 사업 SQL 수를 셌으며 CTE 안의 `SELECT` 토큰 수를 세지 않았다. Startup/pool 연결 잡음은 제외했다.

| 모드 | 매 요청 사업 SQL | 트랜잭션 | 연결 / Redis |
|---|---|---|---|
| cached hot | 위치 SQL 1개 | read-only 1개 | replica 연결 1개, Redis MGET 1회 |
| legacy | 위치 SQL + 혜택 SQL, 총 2개 | 2개 | replica와 source, Redis 없음 |
| joined | 위치 SQL + 혜택 SQL, 총 2개 | read-only 1개 | 같은 replica backend PID, Redis 없음 |

joined-read는 **하나의 SQL이 아니라 동일 read-only 트랜잭션의 두 SQL**이다. 이를 DB 단독 query 성능으로 해석할 수 없다. 비시간 trace 세부내용은 [trace summary](evidence/benefit-source-joined-read-2026-11-10/trace-summary.json)에 있다.

legacy와 joined 응답은 8개 검증 case(viewport, paged viewport, nearby page, category, limit, reversed bounds, empty, after-cursor) 모두 timestamp 제외 후 배열 순서까지 strict하게 일치했다. Cached는 legacy/joined와 populated responses에서 tierBenefit 배열 순서만 달랐고, tier 항목 content를 배열 정렬 후 비교하면 같았다. 배열을 정렬해 strict parity로 간주하지 않았다. category fixture는 0매장이므로 빈 category 결과의 parity만 확인했다.

## 실행 조건과 재현성

- 데이터: 2026-11-02 백업에서 필요한 공개 store/benefit 관련 테이블만 격리 복원한 개발 데이터. 기존 원본 개발 DB/Redis에는 접속하지 않았다. 고정 corpus의 small/medium/dense 크기는 각각 5/46/606 stores다.
- 환경: Apple M3 Pro, 36GB RAM; API Java 17.0.20, runner Java 11.0.32; isolated PostgreSQL 18.4/PostGIS와 Redis 8.4.7.
- 부하: concurrency 4, 15초 warmup 뒤 30초 측정, seed 20261110, identity encoding, closed-loop runner. 각 라운드는 3개 corpus 경로를 반복했다. 이 측정은 사실상 warm cache 조건만 다룬다.
- artifact: 모든 라운드의 `application.jar` SHA-256은 `2cedc895f331df023dd755c8ca1f1b6ba26413fb45239ea57d871ecf857cbded`; corpus SHA-256은 `bdca38e0aef8cca739ae57ef34b6fadd98635605bf0440a7a2067a2a9738a494`. Backend required suite는 1,060 tests, 실패/오류/skip 0으로 통과했고 build도 성공했다. 이 JAR는 기존 사용자 dirty/untracked working-tree 소스가 포함된 동결 산출물이라 commit `bb500f7`만으로 완전히 재현된다고 주장하지 않는다.

재현 명령:

```sh
python3 scripts/benchmarks/run-benefit-source-benchmark.py \
  --jar build/libs/application.jar \
  --runner-java-home /path/to/jdk-11 \
  --output docs/performance/evidence/benefit-source-joined-read-2026-11-10 \
  --modes cached,legacy,joined,joined,legacy,cached \
  --concurrency 4 --warmup 15 --duration 30
```

Wrapper는 API DB/Redis 목적지를 격리 localhost PostgreSQL `15432`와 Redis `16379`로 override하며, wrapper/app 로깅에 SQL trace 옵션이나 JDBC session tracing 옵션을 사용하지 않았다. [실행별 raw runner/evidence JSON](evidence/benefit-source-joined-read-2026-11-10/)에는 설정, 해시, 카운터와 원 측정치가 보존되어 있다. 운영 cache-hit 비율, cold-cache 성능, 운영 부하, 위치와 혜택을 한 SQL로 합친 대안은 측정하지 않았다.
