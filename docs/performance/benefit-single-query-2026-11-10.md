# 지도 혜택: Redis 캐시와 최적 단일 SQL 비교

## 요약

이 비교의 핵심은 warm Redis 혜택 경로와 compact viewport용 최적 비캐시 경로(`single`)다. `single`은 선택된 store의 기존 정렬과 LIMIT을 먼저 적용한 뒤 distinct partner의 혜택 행을 tagged `S+B` `UNION ALL` 결과로 반환한다. partner별 혜택행을 store마다 반복 곱셈하지 않고, typed JDBC row mapping과 기존 DTO assembler를 사용한다. 저장형 read model이나 스키마 변경은 없다.

고정 small/medium/dense 세 입력, 동시성 4, warmup 15초 + 측정 30초, 각 모드 2회씩 수행한 로컬 비교에서 warm cached 경로는 `single`보다 전체 TPS가 39% 높고 p95가 약 32.5% 낮았다. PostgreSQL 컨테이너 CPU 누적량도 완료 요청당 약 49% 낮았다. 다만 small 입력에서는 `single`의 p50/p95가 조금 낮았다. **작은 단발 조회에 혜택 캐시가 항상 필요한 것은 아니다. 반복되는 여러 제휴처 혜택 조회와 이 부하에서는 캐시가 DB 작업을 줄이는 근거가 관찰됐다.** 이는 복제 데이터와 고정 3개 입력에서의 결과이지 운영 용량이나 실제 mixed traffic 검증이 아니다.

## HTTP 결과

모드별 요약은 각 2회 실행의 중앙값이다. 각 percentile은 실행별 histogram percentile의 중앙값이며 pooled percentile이 아니다. TPS는 30초 측정의 drain 완료 요청을 포함한 runner 값이다.

| 경로 | 모드 설정 | 평균 ms | p50 ms | p95 ms | TPS 중앙값 | 완료/실행 | 오류 |
|---|---|---:|---:|---:|---:|---:|---:|
| Redis warm cache | `separate + cached` | 3.326 | 2.453 | 7.079 | 1,200.19 | 35,859 / 36,160 | 0 |
| 비캐시 최적 SQL | `single-query=true` | 4.627 | 2.683 | 10.487 | 862.83 | 26,080 / 25,701 | 0 |
| joined 참고 경로 | `joined-read + cached` | 7.408 | 4.501 | 16.329 | 539.14 | 16,112 / 16,248 | 0 |

실행 순서 `cached → joined → single → single → joined → cached`를 그대로 보존했다. 전체 p95에서는 cached가 `single`보다 낮았지만 small 입력은 예외였다.

| 고정 입력군 | 매장 / 제휴처 | cached mean / p50 / p95 ms | single mean / p50 / p95 ms |
|---|---:|---:|---:|
| small | 5 / 4 | 1.803 / 1.576 / 3.258 | 1.738 / 1.477 / 3.054 |
| medium | 46 / 15 | 2.171 / 1.913 / 3.689 | 2.828 / 2.515 / 4.755 |
| dense | 606 / 78 | 6.004 / 5.830 / 7.742 | 9.314 / 9.124 / 11.470 |

`joined`는 혜택 SQL을 별도 transaction 대신 위치 SQL과 같은 read-only transaction에 실행한 이전 참고 경로다. SQL은 2개 그대로라 single-query의 대체물이 아니다.

## DB 작업 및 CPU 관찰

비시간 HTTP trace는 PostgreSQL의 실제 execute/transaction 기록과 Hibernate/JpaTransactionManager 로그를 대조했다. SQL 텍스트의 `SELECT` 단어 수가 아닌 서버 statement 실행 수를 셌다. 대표 compact viewport 요청은 아래와 같았다.

| 경로 | 사업 SQL / transaction | Redis | 의미 |
|---|---|---|---|
| cached | store SQL 1 / read-only tx 1 | MGET 1 | 저장된 혜택 payload 재사용 |
| single | tagged store+benefit SQL 1 / read-only tx 1 | 명령 0 | DB가 S+B 행 반환, Java에서 DTO 조립 |
| joined | store SQL+benefit SQL 총 2 / read-only tx 1 | 명령 0 | 동일 replica connection의 2 statement |

CPU 값은 각 run의 PostgreSQL/Redis 컨테이너 cgroup `usage_usec` 차이다. 요청당 환산 분모는 해당 run의 `warmup.completed + measurement.completed` 전체 요청이다. 즉 15초 warmup과 30초 측정 구간을 함께 포함한다.

| 경로 | PostgreSQL CPU µs/완료요청 중앙값 | Redis CPU µs/완료요청 중앙값 | PG의 45초 누적 CPU 예 |
|---|---:|---:|---:|
| cached | 1,097.65 | 41.29 | 55.47초, 57.06초 |
| single | 2,136.42 | 2.08 | 80.46초, 78.78초 |
| joined | 1,683.06 | 3.35 | 38.55초, 39.06초 |

이 부하에서 cached의 완료 요청당 PostgreSQL 컨테이너 CPU 중앙값은 `single`보다 48.6% 낮았다(반올림해 약 49%). Redis CPU는 늘었지만 측정된 요청당 수십 µs 수준이었다. 이 수치는 경로별 API/DB container work 차이지 어떤 SQL/필드/fetch/mapping/DTO 조립이 몇 ms 또는 몇 %를 차지하는지 밝히지 않는다. 두 격리 컨테이너의 누적 CPU는 server-process 전용 정밀 프로파일이 아니다. before/after snapshot 명령의 관측 비용도 소량 포함하며, warmup과 측정 처리량을 합산해 나눈 값이다. 이 결과로 운영 전체 PostgreSQL 부하나 다른 RDBMS/GIS/vector 작업 보호가 검증됐다고 주장하지 않는다. PG의 disk block read delta는 각 run에서 0~10 blocks였다.

## 혜택 캐시의 재사용 근거

별도 비시간 probe가 서로 다른 viewport 90개를 실행해 18,782 store appearances와 3,069 partner references를 관찰했다. 총 3,069 references 중 2,981회(97.13%)가 이미 조회된 partner ID의 재참조였다. 이 정형 fixture에서 viewport 좌표는 매번 달랐지만 partner 혜택 데이터는 재사용될 수 있어, 전체 viewport 응답 캐시보다 partner 혜택 payload 캐시 범위에 맞는 근거다.

이 97.13%는 `(전체 partner references - unique partner IDs) / 전체 partner references`로 계산한 **논리적 재참조 기회**다. 운영 Redis hit ratio나 실제 고객 이동 분포가 아니다. 증거는 [cache reuse summary](evidence/benefit-single-query-2026-11-10/cache-reuse-summary.json)에 있으며, 90회 요청 오류는 0이었다.

## 응답 parity와 적용 범위

실제 JDBC SQL을 사용하는 12개 HTTP fixture case가 200을 반환했고, single은 viewport, dense/limit, category, reversed bounds, empty, page controls, populated category 등을 검증했다. Single SQL에도 store 노출 여부를 결정하는 기존 active-benefit eligibility 검사는 남아 있다. timestamp를 제외하고 tierBenefit 배열만 정렬했을 때 benefit ID를 포함한 모든 field content가 cached 결과와 같았다. 하지만 populated 응답 일부는 원래 tierBenefit 배열 순서가 달라 strict JSON equality를 통과하지 못했다. 배열을 정렬해 strict parity라고 부르지 않는다. 배열 순서가 클라이언트의 첫 혜택 선택에 영향을 줄 수 있다.

옵트인 flag `app.map.store-preview-single-query-enabled=true`는 compact viewport 경로만 바꾼다. 기본값은 `false`; cached, legacy, joined 기존 설정은 변경하지 않았다. Page 요청은 기존 separate/cached 제어 경로로 남는다. 전체 증거와 parity 분류는 [trace summary](evidence/benefit-single-query-2026-11-10/trace-summary.json)에 있다.

## 기술 선택을 설명할 때

- **“Redis가 없으면 안 되나요?”** 아니요. 단발 small 조회에서는 single SQL도 빠르고 이 fixture에서는 조금 더 빨랐다. 필요성은 반복 조회율, 제휴처 수, DB 처리량 여유, 데이터 신선도 요구를 놓고 선택해야 한다.
- **“그럼 혜택 캐시를 왜 유지하나요?”** 목적은 여러 viewport 요청이 재사용하는 공개 제휴처 혜택 조회/가공을 DB에서 매번 반복하지 않고, 공간/벡터 업무를 맡은 PostgreSQL의 작업을 줄이는 것이다. 로컬 고정 3입력/동시성 4 측정에서 warm 캐시는 single 대비 TPS와 p95를 개선했고 완료 요청당 PG container CPU도 낮췄다. 90개 다른 viewport fixture에서 partner references의 논리적 반복 기회도 확인됐다. 이 결과는 실제 운영 mixed traffic에서 공간/vector 쿼리 보호를 입증한 것은 아니다.
- **“캐시가 줄이는 일은 무엇인가요?”** 매 요청마다 수행하는 제휴처 혜택 정책/등급 원본 join과 응답 정규화·재조립 작업을 줄이고, 이미 조립된 partner payload를 재사용한다. 이것은 PostgreSQL과 Redis의 storage 성능만 일대일로 비교한 실험은 아니다.
- **“무엇을 더 부담하나요?”** 캐시 최신성, 무효화, 장애 시 fallback, 운영 복잡성이다. 이번 비교는 이런 비용이나 운영 hit ratio를 측정하지 않았다.
- **“Redis를 이미 쓰는 게 근거인가요?”** repository history의 `974b40f`(2026-03-22)는 기존 Auth/OTP Redis 활용 이후 혜택 캐시를 추가한 흐름을 보여준다. 기존 Redis가 있다는 사실만으로 혜택 캐시가 필수라는 결론을 내리지는 않는다.

## 실험 조건과 한계

- 고정 3 input, concurrency 4, warmup 15초 + 측정 30초, seed 20261110, identity encoding. same JAR와 2026-11-02 backup의 격리 PostgreSQL 18.4/PostGIS 및 Redis 8.4.7를 사용했다. 원본 개발 DB/Redis나 운영 서버에 연결하지 않았다.
- isolated database는 store 73,715, partner 486, benefit 973, benefit policy 1,112, tier benefit 4,807 rows를 포함하고 사용자/인증/즐겨찾기 기록은 제외했다. Redis는 이전부터 준비된 warm fixture cache를 사용했다.
- 호스트는 Apple M3 Pro/36GB, API Java 17.0.20, load runner Java 11.0.32다. DB/Redis snapshot에서 관측한 metric은 warmup+measurement 누적이며 서버 단독 profiled CPU가 아니다.
- API는 branch `perf/benefit-db-direct-20261110`에서 freeze한 source commit `37d1544`로 빌드했고 JAR SHA-256은 `65defdd46bc1289a5d7aa3bf355ddbac1f4af06122adb79151ac491fd3eb6d8b`. JAR에는 frozen working tree의 기존 수정 및 untracked source도 포함되어 있어 commit `37d1544`만으로 완전히 재현된다고 주장하지 않는다. 실행별 JAR/corpus/source hash와 raw counters를 evidence에 보존했다.
- Required suite 결과는 1,065 tests, 0 failures/errors/skips, build exit 0이다. 측정 당시 `single-query-enabled=false`가 기본이었고 새 single 경로는 명시적인 local flag로만 켰다. 변경은 push/deploy하지 않았다.
- 실제 mixed production load, 실사용 Redis hit ratio, update/invalidation 비용, cache failure behavior, SQL/JVM 구간별 profiler는 측정하지 않았다.

## 재현

isolated test PG `127.0.0.1:15432/benefitbench`, Redis `127.0.0.1:16379`를 준비하고, API 기동 시 wrapper가 목적지를 명시적으로 override한다. logging trace/JDBC session 옵션은 타이밍 실행에서 사용하지 않는다.

```sh
python3 scripts/benchmarks/run-benefit-source-benchmark.py \
  --jar build/libs/application.jar \
  --runner-java-home /path/to/jdk-11 \
  --output docs/performance/evidence/benefit-single-query-2026-11-10 \
  --modes cached,joined,single,single,joined,cached \
  --concurrency 4 --warmup 15 --duration 30
```

실행별 raw runner/evidence JSON, source/JAR hash, DB/Redis snapshot, 90 viewport reuse summary와 non-timed trace는 [evidence directory](evidence/benefit-single-query-2026-11-10/)에 있다. 기존 `benefit-source-2026-11-10.md` 및 그 evidence는 변경하지 않았다.
