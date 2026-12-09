# ITPLACE User API

ITPLACE 사용자 서비스 백엔드입니다.
사용자 인증, 혜택 탐색, 지도 기반 제휴처 검색, 관심 혜택, 이벤트, AI 추천·질문 기능을 제공합니다.

## 주요 기능

- 일반 회원가입 / 로그인 / 로그아웃
- Kakao OAuth 로그인
- JWT 기반 인증과 refresh token 처리
- 이메일 인증과 reCAPTCHA 검증
- 사용자 정보 조회 / 수정 / 탈퇴
- Kakao 좌표 기반 주변 제휴처 검색
- 제휴처 카테고리 / 키워드 검색
- 혜택 목록, 상세, 등급별 혜택 조회
- 관심 혜택 등록 / 삭제 / 조회
- 사용자 행동 로그 저장
- 개인 맞춤 추천과 AI 질문 응답
- 사용자 혜택 채팅 REST 및 Server-Sent Events (SSE) API
- Swagger / OpenAPI 문서 제공

## 기술 스택

- Java 17
- Spring Boot 3.4.7
- Spring Web / WebFlux
- Spring Security / OAuth2 Client
- Spring Data JPA
- Flyway
- PostgreSQL
- MongoDB
- Redis
- Elasticsearch Java Client (ES 검색 프로필 사용 시)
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
- 검색 백엔드: 기본 ES 설정 또는 `postgres` 프로필의 PostgreSQL/pgvector 구성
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

`application.yml`의 기본값은 `AI_ENABLED=false`이며, 이는 모델·임베딩 호출 및 색인 작업의 기본 동작을 제어합니다. 혜택 채팅은 이때도 검색 결과를 근거로 한 결정형 응답을 제공할 수 있습니다. 반면 모델 생성이 필요한 질문 추천, 맞춤 추천, AI 매장 검색 등 일부 경로는 인증·요청 조건을 통과한 뒤 `503 / AI_DISABLED`를 반환합니다. 2026-11-04 userapi-blue에서 읽기 전용으로 관측한 설정은 `prod,postgres`, `AI_ENABLED=true`, `EMBEDDING_PROVIDER=local` (KURE v1, 1024차원), `AI_INDEXING_ENABLED=false`, `BENEFIT_RAG_SYNC_ENABLED=true`였습니다. 이는 그 시점의 환경 설정이며 저장 vector 수나 전체 색인 coverage를 뜻하지 않습니다.

기본 검색 제공자는 ES입니다. `postgres` 프로필은 혜택 검색·지도 검색 일부 경로를 PostgreSQL로 전환하며, pgvector 벡터 검색은 PostgreSQL 검색 구성과 저장된 임베딩이 있을 때 사용할 수 있습니다. 이 profile의 런타임 적용 여부는 배포 설정으로 확인해야 합니다. KURE는 `EMBEDDING_PROVIDER=local` 및 `EMBEDDING_BASE_URL`을 통한 임베딩 공급자 선택 옵션입니다. 설정 설명은 [PostgreSQL 검색 전환](docs/postgres-search-transition.md), [KURE 연동](docs/kure-oci-integration.md)을 참고하세요.

색인 자동화 기본값은 꺼져 있습니다. `BENEFIT_RAG_SEED_ENABLED`, `BENEFIT_RAG_SYNC_ENABLED`, `QUESTION_INDEX_SEED_ENABLED`, `STORE_INDEX_SEED_ENABLED`로 작업별 동작을 설정합니다. 질문·매장 인덱스와 웹 AI 화면의 활성 여부는 별도 설정입니다. 현행 개발 문서 인덱스는 [docs/README.md](docs/README.md)입니다.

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

정적 명세는 실제 HTTP controller 기준으로 관리하며, 채팅 SSE와 내부 API를 포함한 인증·요청·응답 계약은 [Swagger 스펙](src/main/resources/static/swagger.yml)을 확인합니다. 문서 현황과 개발 상태는 [개발 문서 인덱스](docs/README.md)를 참고하세요.

- Swagger UI: `http://localhost:8080/swagger-ui.html`
- OpenAPI JSON: `http://localhost:8080/v3/api-docs`
- 정적 Swagger 스펙: `src/main/resources/static/swagger.yml`

## 프로젝트 구조

```text
src/main/java/com/itplace/userapi/
  ai/          AI 기능
    chat/      혜택 채팅 REST/SSE (BenefitChatController)
    question/  질문형 추천·검색
  benefit/     혜택 조회
  common/      공통 설정/응답/유틸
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
