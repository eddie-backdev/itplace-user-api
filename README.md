# 잇플레이스 사용자 API

잇플레이스 웹과 앱에서 회원 로그인, 멤버십 혜택 검색과 추천, 주변 제휴 매장 조회를 제공하는 사용자 API입니다.

ITPLACE 웹과 Android 앱에 사용자 기능을 제공하는 Spring Boot API입니다. 인증, 통신사 혜택과 제휴처 탐색, 지도 검색, 관심 혜택, 이벤트와 추천을 담당합니다. 관리자 수집·검수 API는 별도 `itplace-admin-api`에 있습니다.

웹과 앱의 공개 서비스는 [잇플레이스 웹](https://itplace.click/)에서 확인할 수 있습니다. API는 [로컬 실행](#시작하기) 후 [OpenAPI 문서](#api-문서)를 확인하세요.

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
