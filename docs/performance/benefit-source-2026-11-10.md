# 지도 혜택 조회: Redis 캐시와 PostgreSQL 직접 경로

## 결과

같은 JAR·PostgreSQL 복사본·Redis 복사본·지도 요청으로 warm Redis 경로와 direct benefit projection 경로를 ABBA 순서로 각각 두 번 측정했다. **이 데이터와 부하에서 warm Redis 경로가 더 빨랐다.** direct 경로는 응답 오류가 없었지만, 처리량은 약 54% 낮고 전체 p95는 약 2.17배 높았다. 이 결과로 기본 경로를 direct로 바꾸지 않는다.

| 순서 | 경로 | 완료 요청 / 오류 | 성공 TPS | 평균 ms | p50 ms | p95 ms | p99 ms |
|---:|---|---:|---:|---:|---:|---:|---:|
| 1 | cached | 36,220 / 0 | 1,207.22 | 3.306 | 2.429 | 7.043 | 7.937 |
| 2 | direct | 16,949 / 0 | 564.72 | 7.072 | 4.116 | 15.154 | 16.410 |
| 3 | direct | 16,783 / 0 | 559.27 | 7.142 | 4.240 | 15.306 | 16.574 |
| 4 | cached | 36,230 / 0 | 1,207.52 | 3.306 | 2.453 | 6.974 | 8.016 |

두 실행의 중앙값 기준 cached는 1,207.37 TPS, direct는 561.99 TPS였다. 실행별 p95 범위는 각각 6.974–7.043ms와 15.154–15.306ms다. 아래 route별 p50/p95/p99는 두 trial의 **실행별 percentile 중앙값**이며, 원본 요청을 합친 pooled percentile이 아니다. Percentile은 MapLatencyRunner의 로그 histogram 상한이며 약 1% 버킷이다. TPS 분모는 요청 drain 시간을 포함한다.

| 응답 크기 | 같은 입력에서 반환된 stores / partners | 경로 | p50 ms | p95 ms | p99 ms |
|---|---:|---|---:|---:|---:|
| small | 5 / 4 | cached | 1.568 | 3.274 | 4.178 |
| small | 5 / 4 | direct | 2.394 | 3.424 | 4.116 |
| medium | 46 / 15 | cached | 1.913 | 3.689 | 4.304 |
| medium | 46 / 15 | direct | 4.158 | 6.067 | 6.802 |
| dense | 606 / 78 | cached | 5.744 | 7.703 | 8.724 |
| dense | 606 / 78 | direct | 14.205 | 16.086 | 17.419 |

small, medium, dense의 평균 body 크기는 약 7.4KB, 39.7KB, 302.9KB였다. 세 입력 모두 두 경로가 같은 수의 stores와 partners를 반환했다.

## 응답 동등성

Timestamp만 제외하고 object key를 정렬해 비교했으며 배열 순서는 그대로 두었다. 세 응답 모두 **strict JSON parity는 실패**했다. store ID 배열과 partner ID 배열의 순서는 같았고, partner의 나머지 scalar 필드 및 tier benefit 항목의 내용은 ID 기준으로 같았다. tier benefit 배열 순서만 달랐다: small 4/4, medium 15/15, dense 76/78 partner 배열에서 같은 항목이 다른 순서로 나왔다. 이 배열을 정렬해 동등하다고 주장하지 않는다. 배열 순서가 클라이언트의 첫 항목 선택에 영향을 줄 수 있으므로 direct 경로의 응답 계약상 한계로 남긴다. [parity 집계](evidence/benefit-source-2026-11-10/parity-summary.json).

## 무엇을 비교했나

두 경로 모두 기존 지도 매장 위치 SQL을 실행한다. cached 경로는 그 뒤 Redis에서 partner별 혜택을 MGET으로 읽는다. direct 경로는 위치 SQL 뒤 별도의 `PartnerBenefitDirectRepository` JPA interface projection query를 실행한다. 이 query는 `Benefit → Partner`, 그리고 left join으로 `BenefitCarrierPolicy → CarrierTierBenefit`을 읽고, 새 `REQUIRES_NEW` 트랜잭션 안에서 응답 DTO로 조립한다. **direct는 위치와 혜택을 하나의 SQL로 합친 결과가 아니다.** 측정치는 이 API 경로의 HTTP 응답이며 PostgreSQL 단독 query 시간으로 해석하면 안 된다.

캐시가 이미 채워진 구간에서 Redis 명령 통계는 cached 실행의 각 45초 구간에서 MGET 51,519회와 51,677회, keyspace miss 0이었다. 따라서 이 시험의 cached 측정 요청은 warm cache였다. direct 실행에서는 애플리케이션 MGET이 없었다. Redis 통계의 45초에는 runner의 15초 warmup과 30초 측정이 함께 들어간다. PostgreSQL 통계도 동일하게 warmup과 측정이 합쳐진 구간이므로 요청당 query 수를 역산하지 않는다. 네 실행 모두 PostgreSQL 통계상 disk block read는 0이었다. 상세 카운터는 [실행별 evidence](evidence/benefit-source-2026-11-10/)에 있다.

## 데이터와 실행 조건

2026-11-02 로컬 백업을 원본과 분리한 disposable PostgreSQL 18.4/PostGIS 및 Redis 8.4.7 컨테이너에 복원했다. 데이터는 `store` 73,715행, `partner` 486행, `benefit` 973행, `benefitCarrierPolicy` 1,112행, `carrierTierBenefit` 4,807행, membership grade 15행, membership program 2행, partner category 10행이다. 회원, 인증정보, 즐겨찾기, 사용기록, 추천 기록은 복원하지 않았다. active·좌표가 있는 store 중 64,402개가 활성 혜택 partner와 매칭됐고, 813개는 활성 혜택이 없었으며, 8,500개는 store/partner 이름 매칭에서 제외됐다.

| 조건 | 값 |
|---|---|
| 호스트 | Apple M3 Pro, 36GB RAM |
| API runtime / runner | Java 17.0.20 / Java 11.0.32 |
| PostgreSQL / Redis | PostgreSQL 18.4 aarch64 / Redis 8.4.7 |
| trial | cached → direct → direct → cached, 각 경로 2회 |
| 부하 | concurrency 4, warmup 15초, 측정 30초, seed 20261110, identity encoding |
| 입력 | 같은 중심 좌표 37.525, 127.075의 0.01° / 0.02° / 0.05° 사각형, 각 1/3 비율 |
| API 설정 | `local,loadtest`; Flyway 끔, Hibernate DDL `none`, cluster snapshot/summary refresh 끔 |
| DB 및 Redis | 새 volume, API 접속은 localhost `15432` / `16379`; 기존 개발 DB `5432`와 Redis `6379`에는 접속하지 않음 |

모든 요청은 localhost의 compact preview API였고, 압축 없이 응답 body 완료까지 잰 closed-loop 부하다. 각 trial의 시작 전 readiness 요청과 15초 warmup은 measurement 통계에서 제외했다. API·DB·Redis·부하 발생기는 한 호스트를 공유한다. 이는 로컬 개발 데이터와 이 동시성 조건의 비교이며 운영 부하나 클라우드 용량 측정이 아니다.

API와 direct/cached 비교는 SHA-256 `0f6800f862ece8ff335cfa9951ed499ed28185aad41001bb72a0eb28ff1b56c4`인 같은 `application.jar`로 수행했다. 이 JAR에는 동결된 working tree의 기존 수정 및 untracked app 소스가 포함돼 있으며 `b1e3989` commit만으로는 같은 artifact를 재현할 수 없다. backend required suite는 **1,047 tests, 실패/오류/skip 0**, required build는 성공했다. 실행별 JAR·source·corpus 해시와 원자료는 [evidence 디렉터리](evidence/benefit-source-2026-11-10/)에 저장했다.

## 재현

disposable DB/Redis를 준비한 뒤 같은 복사 데이터와 포트에서 실행한다. wrapper는 API 프로세스의 DB/Redis 목적지를 다음 값으로 고정 override한다: `SPRING_PROFILES_ACTIVE=local,loadtest`, `PG_URL`/`PG_REPLICA_URL=jdbc:postgresql://127.0.0.1:15432/benefitbench`, `REDIS_HOST=127.0.0.1`, `REDIS_PORT=16379`. 나머지 필수 외부 연동 값은 dummy placeholder다. migration과 ORM DDL은 비활성화한다.

```sh
python3 scripts/benchmarks/run-benefit-source-benchmark.py \
  --jar build/libs/application.jar \
  --runner-java-home /path/to/jdk-11 \
  --output docs/performance/evidence/benefit-source-2026-11-10
```

wrapper는 [기존 MapLatencyRunner](../../scripts/loadtest/MapLatencyRunner.java)와 [고정 corpus](../../scripts/benchmarks/benefit-source-corpus.tsv)를 사용하고, 실행마다 API를 해당 source mode로 재시작한다. PostgreSQL/Redis의 통계 snapshot은 warmup과 measurement를 모두 포함한다. [네 개의 원본 JSON](evidence/benefit-source-2026-11-10/)은 결과값을 다시 계산할 수 있도록 보존한다.

이 결과는 warm Redis hit 경로와 현재 direct benefit query 경로만 비교했다. Cache miss/cold 동작, 운영의 실제 cache hit ratio, 위치와 혜택 조회를 하나의 SQL로 통합한 대안은 측정하지 않았다.
