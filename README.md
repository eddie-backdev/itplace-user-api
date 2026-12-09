# ITPLACE User API

ITPLACE 사용자 서비스 백엔드입니다.
사용자 인증, 혜택 탐색, 지도 기반 제휴처 검색, 관심 혜택, 이벤트, AI 추천·질문 기능을 제공합니다.

## 주요 기능

- 일반 회원가입 / 로그인 / 로그아웃
- Kakao OAuth 로그인
- JWT 기반 인증과 refresh token 처리
- 이메일 인증과 reCAPTCHA 검증
- 사용자 정보 조회 / 수정 / 탈퇴
- LG U+ 멤버십 정보 연동 흐름
- Kakao 좌표 기반 주변 제휴처 검색
- 제휴처 카테고리 / 키워드 검색
- 혜택 목록, 상세, 등급별 혜택 조회
- 관심 혜택 등록 / 삭제 / 조회
- 스크래치 쿠폰 이벤트와 쿠폰 사용 처리
- 사용자 행동 로그 저장
- 개인 맞춤 추천과 AI 질문 응답
- 사용자 채팅 상담 WebSocket API
- Swagger / OpenAPI 문서 제공

## 기술 스택

- Java 17
- Spring Boot 3.4.7
- Spring Web / WebFlux / WebSocket
- Spring Security / OAuth2 Client
- Spring Data JPA
- Flyway
- PostgreSQL
- MongoDB
- Redis
- Elasticsearch Java Client
- Spring AI / OpenAI
- JWT
- Spring Mail
- Springdoc OpenAPI
- Gradle

## 시작하기

### 1. 사전 준비

- Java 17
- PostgreSQL
- Redis
- MongoDB
- Elasticsearch
- OpenAI API key
- Kakao OAuth app
- Kakao Local REST API key (좌표→주소 변환)
- Google reCAPTCHA secret

### 2. 환경 변수 설정

`.env.example`을 참고해 로컬 `.env` 또는 실행 환경 변수를 구성합니다.

```env
SPRING_PROFILES_ACTIVE=local
PG_URL=jdbc:postgresql://localhost:5432/itplace
PG_USERNAME=postgres
PG_PASSWORD=
REDIS_HOST=localhost
MONGODB_URI=mongodb://localhost:27017/itplace
JWT_SECRET=
OPENAI_API_KEY=
KAKAO_CLIENT_ID=
KAKAO_CLIENT_SECRET=
KAKAO_REST_API_KEY=
```

로컬 프로필은 `src/main/resources/application-local.yml`의 placeholder 값을 포함합니다. 실제 외부 연동이 필요한 기능은 개인 환경 값으로 교체해야 합니다.

AI 기능은 현재 기본 비활성화 상태(`AI_ENABLED=false`)입니다. 질문형·맞춤 추천 및 AI 매장 API는 기존 인증 검사 후 `503 / AI_DISABLED`를 반환하며, 혜택 검색은 임베딩 없이 키워드 검색을 사용합니다. 혜택 RAG 초기·주기 동기화와 질문·매장 초기 데이터 색인도 실행하지 않습니다. 일반 지도 검색을 위한 매장 ES 인덱스 확인은 유지합니다.

재개하려면 `AI_ENABLED=true`로 설정하고 재시작합니다. 자동 색인은 `BENEFIT_RAG_SEED_ENABLED`, `BENEFIT_RAG_SYNC_ENABLED`, `QUESTION_INDEX_SEED_ENABLED`, `STORE_INDEX_SEED_ENABLED` 중 필요한 항목을 별도로 켭니다. 전체 스위치가 꺼져 있으면 개별 색인 설정이 `true`여도 실행하지 않습니다. 웹 AI 화면은 `itplace-user-front/src/config/features.ts`에서 별도로 제어합니다.

### 3. 로컬 실행

```bash
./gradlew bootRun
```

지도 API 성능을 재현할 때는 일반 개발 실행과 분리된 `local,loadtest` 프로필을 사용합니다. 커넥션 풀 단계별 비교와 필수 수집 지표는 [지도 API 부하 테스트 가이드](docs/map-load-testing.md)를 참고합니다.

기본 프로필은 `local`이며, 사용자 API는 로컬에서 `8080` 포트를 사용합니다.

## 검증 및 빌드

```bash
./gradlew test
./gradlew build -x test
```

## 데이터베이스 마이그레이션

Flyway가 애플리케이션 시작 시 `sourceDataSource`에 아직 적용되지 않은
`src/main/resources/db/migration/V*.sql`을 순서대로 실행합니다. Hibernate의
`ddl-auto=validate`는 Flyway 실행 후 엔티티와 운영 스키마가 일치하는지 검증합니다.

기존 운영 DB를 Flyway에 처음 편입할 때만 `FLYWAY_BASELINE_ON_MIGRATE=true`로
기동해 `20260722.0`을 baseline으로 기록한 뒤 후속 마이그레이션을 적용합니다.
`flyway_schema_history`가 생성된 것을 확인한 후에는 다시 `false`로 전환합니다.
`admin-api` DB는 별도 데이터베이스이므로 이 저장소의 Flyway 이력에 포함되지 않습니다.

## API 문서

- Swagger UI: `http://localhost:8080/swagger-ui.html`
- OpenAPI JSON: `http://localhost:8080/v3/api-docs`
- 정적 Swagger 스펙: `src/main/resources/static/swagger.yml`

## 프로젝트 구조

```text
src/main/java/com/itplace/userapi/
  ai/          AI 질문/추천
  benefit/     혜택 조회
  chat/        사용자 채팅 상담
  common/      공통 설정/응답/유틸
  event/       이벤트와 쿠폰
  favorite/    관심 혜택
  log/         사용자 행동 로그
  map/         지도 기반 제휴처 검색
  partner/     제휴처 정보
  recommend/   추천
  security/    인증/인가
  user/        사용자 정보
```

## 배포

현재 지원되는 배포 경로는 `.github/workflows/oci-bluegreen-deploy.yml`과 `scripts/deploy-userapi.sh`입니다.
과거 `.disabled` 워크플로우는 보존용이므로 재활성화 전 현재 OCI 배포 경로와 차이를 확인해야 합니다.

## 연관 레포지토리

- User Front: `itplace-user-front`
- Admin Front: `itplace-admin-front`
- Admin API: `itplace-admin-api`

## 격리 부하 실험: PostgreSQL 혜택 사전 구성 vs Redis

이 실험 경로는 기본 OFF이며 viewport batch 미리보기만 대상으로 한다. 원본 benefit/policy/tier를 매 요청마다 조인하는 기존 `store-preview-single-query-enabled`와 별개의 경로다. 새 JAR 하나로 두 모드를 실행한다. 운영·개발 DB 대신 복제한 정적 fixture를 사용한다.

`V20261112_0001__create_partner_benefit_payload.sql`은 `partner_id BIGINT PRIMARY KEY`, `payload TEXT NOT NULL`, `updated_at TIMESTAMPTZ`를 만든다. JSON 내부 검색을 하지 않으므로 JSONB 변환은 하지 않는다. payload는 Redis의 `CacheConfig`에 등록된 `Jackson2JsonRedisSerializer<List<BenefitCacheDto>>`의 바이트 그대로다. 타입 메타데이터가 있는 빈 ArrayList도 저장되므로 빈 혜택은 명시적인 행이며 누락 행과 다르다.

격리 fixture 환경 변수와 기존 공통 실행 인자(프로필 `local,postgres,loadtest`, 전용 PG/Redis 주소, refresh OFF 등)를 설정한 뒤 준비용 프로세스를 실행한다. `JAR`는 이후 두 측정에서 사용할 동일 파일 경로다.

```bash
java -jar "$JAR" \
  --app.map.partner-benefit-snapshot-rebuild=true \
  --app.map.partner-benefit-snapshot-prewarm-redis=true \
  --logging.level.com.itplace.userapi.map.service.PartnerBenefitSnapshotRebuildRunner=INFO
```

ApplicationRunner는 전체 partner ID(이 fixture에서는 486개)를 정렬해 Redis 원본 로더 `loadBenefits`로 같은 `List<BenefitCacheDto>`를 구성한다. source 라우팅의 REPEATABLE READ 쓰기 트랜잭션 하나에서 source 읽기, 전체 payload upsert, 사라진 partner 제거 및 전체 행 수 검증을 수행한다. 실패 시 모두 rollback한다. 기존 benefit refresh queue는 읽거나 삭제하지 않는다. 성공 후 로그의 `rows=486 bytes=... sha256=... elapsedMs=...`를 보관한다. SHA-256은 정렬된 각 `partner_id:byte_length:`와 payload 바이트를 연결해 계산한다. `prewarm-redis`는 이 커밋 이후 source DB에서 payload를 읽고 같은 RedisCache에 역직렬화한 값을 넣는다. 기존 TTL 7일을 사용하며 JSON 바이트 형식은 동일하다. 준비 성공 및 prewarm 행 수 확인 후 준비 프로세스를 종료한다.

```sql
SELECT count(*) AS rows, sum(octet_length(payload)) AS payload_bytes
FROM partner_benefit_payload;
-- 486 rows; 혜택이 없는 partner도 삭제하거나 NULL로 만들지 않는다.
```

측정 프로세스에는 두 준비 flag를 false로 지정한다. 공통 지도 cluster snapshot/MV Redis 및 refresh 설정은 두 모드에서 동일하게 유지한다.

```bash
# Redis mode (기존 기본 경로)
java -jar "$JAR" \
  --app.map.partner-benefit-snapshot-enabled=false \
  --app.map.partner-benefit-snapshot-rebuild=false \
  --app.map.partner-benefit-snapshot-prewarm-redis=false \
  --app.map.store-preview-single-query-enabled=false \
  --app.map.store-preview-benefit-read-mode=separate \
  --app.map.partner-benefits-source=cached

# DB-precomputed mode
java -jar "$JAR" \
  --app.map.partner-benefit-snapshot-enabled=true \
  --app.map.partner-benefit-snapshot-rebuild=false \
  --app.map.partner-benefit-snapshot-prewarm-redis=false \
  --app.map.store-preview-single-query-enabled=false \
  --app.map.store-preview-benefit-read-mode=separate \
  --app.map.partner-benefits-source=cached
```

Redis mode는 기존 매장 읽기 트랜잭션 종료 후 partner별 MGET과 typed 역직렬화를 수행한다. DB-precomputed mode는 기존 visible/selected store 필터·정렬·LIMIT을 유지하고 DISTINCT partner ID와 payload를 UNION ALL 결과로 한 SQL/한 read-only 트랜잭션에서 가져온다. 매장마다 payload를 반복 반환하지 않는다. JDBC 트랜잭션 종료 후 같은 typed 역직렬화 및 기존 `toPreviewBatch` 응답 조립(혜택 필터·제휴처 공유·매장별 override 포함)을 수행한다. 요청한 partner의 payload 누락/손상은 오류로 드러내며 빈 혜택으로 숨기지 않는다. flag가 OFF면 기존 direct/single-query/cached 경로가 유지된다.

원본이 바뀌어도 자동으로 DB payload를 갱신하지 않는다. 명시적인 rebuild와 필요한 Redis prewarm을 다시 실행해야 한다. integration test는 누락/손상/빈 목록/순서, 동일 serializer, 원자적 rollback 및 source 변경 후 명시 갱신을 검증한다. 이번 100 VU·30분 실험은 fixture가 정적이고 refresh가 OFF라서 운영 최신성 보장을 평가하지 않는다. 7일 TTL로 30분 구간에 만료는 발생하지 않는다.
