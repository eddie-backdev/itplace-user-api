# User API 개발 문서 인덱스

기준일: 2026-11-04. 현재 HTTP 계약은 `src/main/java/**Controller.java` 및 보안 필터 설정을 기준으로 확인하고, 배포된 환경의 실제 플래그·프로필은 해당 런타임 설정으로 확인합니다.

## 현재 상태와 계약

- 정적 OpenAPI 계약: [swagger.yml](../src/main/resources/static/swagger.yml)
- 실행 명령, 기본 설정, 의존 서비스 개요: [README](../README.md)
- 혜택 채팅의 REST/SSE, fallback, 요청·응답 필드: [Benefit chat API](benefit-chat.md)
- PostgreSQL 검색·pgvector 전환과 단계별 readiness 기록: [PostgreSQL 검색 전환](postgres-search-transition.md), [검색·채팅 readiness 기록](search-chat-readiness.md)
- KURE 임베딩 endpoint 설정: [KURE OCI 연동](kure-oci-integration.md)
- 지도 클러스터 snapshot 및 재현 절차: [클러스터 snapshot](map-cluster-snapshot.md), [지도 부하 테스트](map-load-testing.md)
- 추천 이벤트·rank trace 계약: [추천 trace 계약](recommendation-event-rank-trace-contract.md)
- 참조 코드 운영: [Reference codes](../../docs/reference-codes-operations.md)

## 설정 기본값과 배포 상태

`application.yml` 기준 `AI_ENABLED` 기본값은 `false`이고 색인 관련 플래그도 기본적으로 꺼져 있습니다. 이는 소스 기본값이며 배포 런타임 설정을 확인한 결과가 아닙니다. AI가 꺼져도 혜택 채팅은 결정형 검색·응답을 제공할 수 있고, 모델 호출이 필요한 일부 API는 `AI_DISABLED` 오류를 반환합니다.

기본 검색 제공자는 ES이며 `application-postgres.yml`의 `postgres` 프로필은 PostgreSQL 검색 경로를 선택합니다. pgvector 검색과 임베딩 사용은 검색 제공자, 저장된 vector, embedding 설정 및 별도 런타임 플래그에 달려 있습니다. KURE는 `EMBEDDING_PROVIDER=local` 구성의 공급자 선택지입니다. 2026-11-04 userapi-blue 읽기 전용 설정 관측은 `SPRING_PROFILES_ACTIVE=prod,postgres`, `AI_ENABLED=true`, `EMBEDDING_PROVIDER=local` (KURE v1, 1024차원), `AI_INDEXING_ENABLED=false`, `BENEFIT_RAG_SYNC_ENABLED=true`였습니다. 이 값은 해당 시점의 해당 배포 설정이며 저장 vector 수, 전체 임베딩 coverage, 색인 품질을 뜻하지 않습니다.

## 개발·배포 기준점

저장소 기준 HEAD `69052ea`(2026-10-31)는 현재 작업공간에서 2026-10-31 production 배포 기준으로 기록되어 있습니다. 작업공간에 보이는 2026-11-02 category 복구 코드·migration 변경은 미커밋 작업 중이며 배포된 상태로 간주하지 않습니다. dated performance/readiness 문서는 해당 날짜와 환경의 역사적 evidence이며 현재 런타임 측정값으로 인용하지 않습니다.

## 과거 보고서 사용

`docs/performance/`의 날짜별 결과와 `docs/evaluation/` 산출물은 실행 당시 조건·코드·환경의 기록입니다. 현재 코드 동작은 위의 현행 계약과 소스에서 확인하고, 성능 수치는 보고서에 기재된 실행 조건 및 날짜를 함께 인용하세요. 저장소 밖의 로컬 artifact 경로는 모든 개발 환경에서 접근 가능하다고 보장되지 않습니다.

## 2026-11-04 문서 갱신 검증

정적 Swagger는 운영 OpenAPI 기준의 72개 연산과 필터 로그인 1개를 포함해 68 paths/73 operations다. strict YAML, operationId 고유성, 내부 schema 참조, 운영 method/path coverage 및 CSRF 요청 헤더를 확인했다. 보안 요구의 상속까지 대조해 공개 44개 연산은 `security: []`, 보호 23개는 `cookieAuth`, 내부 6개는 `internalApiKey`로 구분했다. `/auth/reissue`는 access 인증 없이 호출하지만 refresh 쿠키가 필요하다. 합성 query parameter인 `csrfToken`은 제거하고 `Pageable`은 실제 page/size/sort로 문서화했다. `OpenApiConfig` 수정은 설명·쿠키 이름 등 문서 메타데이터만 해당한다.

현재 로컬 전체 워크트리에서 `./scripts/test-required.sh --no-daemon`은 991개 테스트, 실패·오류·skip 없이 통과했고 `./gradlew build -x test --no-daemon`도 통과했다. 기존 미커밋 카테고리 수정이 포함된 로컬 검증이며 이번 문서 작업으로 운영 배포·DB migration·재임베딩을 수행하지 않았다.
