# ITPLACE 추천 시스템 아키텍처

이 문서는 `itplace-user-api`의 추천 시스템 구조와 과거 설계 결정을 기록한다. 현재 검색 구현은 Elasticsearch 기본 경로와 PostgreSQL/pgvector 프로필을 함께 지원하며, 2026-11-04 userapi-blue에서는 `prod,postgres`가 관측됐다. 현재 API 계약·설정 상태는 [개발 문서 인덱스](README.md)를 기준으로 하고, 아래 단계별 ES 설명은 작성 당시 근거로 해석한다. 범위는 개인화 추천, 질문형 추천, Benefit RAG다.

## 1. 시스템 범위

| 구분 | 엔드포인트 | 주 구현 | 용도 |
| --- | --- | --- | --- |
| 개인화 추천 | `GET /api/v1/recommendations` | `recommend/*`, `ai/rag/*` | 로그인 사용자의 통신사/등급, 행동 로그, 즐겨찾기, ES 벡터 후보를 조합해 제휴처/혜택 추천 |
| 질문형 추천 | `GET /api/v1/questions/recommend` | `ai/question/*`, `ai/rag/*` | 사용자의 자연어 질문과 위치를 기반으로 근처에서 이용 가능한 제휴처 추천 |
| 질문 메모리 검색 | `GET /api/v1/questions/search` | `QuestionSearchController#searchSimilarQuestion` | `questions` ES 인덱스 검색용 deprecated/offline 성격 보조 API |
| 추천 추적/평가 기반 | 내부 저장 | `recommend/trace/*`, `RecommendationTraceRecorder` | 개인화 추천 요청 단위 rank trace와 응답 attribution 저장 |

## 2. 주요 컴포넌트

### 2.1 개인화 추천 패키지

- `recommend/controller/RecommendationController.java`
  - `/api/v1/recommendations` HTTP 진입점.
  - `@AuthenticationPrincipal PrincipalDetails`에서 `userId`를 가져와 서비스 호출.
- `recommend/service/RecommendationServiceImpl.java`
  - 개인화 추천 orchestration 담당.
  - 캐시 조회, invalidation 판단, single-flight 조율, 사용자 feature 로딩, 후보 검색, 재랭킹, trace 기록을 수행.
- `recommend/service/RedisRecommendationGenerationLock.java`
  - 사용자별 Redis lock으로 동시 cache miss의 중복 embedding/검색/LLM 호출을 막는다.
  - 고유 token과 TTL을 사용하고 Lua compare-and-delete로 소유자만 lock을 해제한다.
- `recommend/service/RecommendationPersistenceService.java`
  - source DB 기반 active batch 조회와 persistent invalidation 확인을 담당한다.
  - 기존 batch 비활성화와 새 batch 저장을 외부 호출과 분리된 짧은 transaction으로 처리한다.
- `recommend/service/UserFeatureServiceImpl.java`
  - 사용자 profile, Mongo 행동 로그, 즐겨찾기를 `UserFeature`로 조립.
- `recommend/service/OpenAIServiceImpl.java`
  - 개인화 추천의 ES 벡터 후보 조회 위임, deterministic rank 계산, LLM JSON 응답 constraint, fallback 추천 생성 담당.
- `recommend/repository/RecommendationRepository.java`
  - `recommendations` RDB 테이블의 active batch/cache 조회와 비활성화 담당.
- `recommend/service/RecommendationTraceRecorder.java`
  - 요청별 rank trace를 `recommendation_rank_traces`에 저장.

### 2.2 질문형 추천 패키지

- `ai/question/controller/QuestionSearchController.java`
  - `/api/v1/questions/recommend` 진입점.
  - `/api/v1/questions/search`는 deprecated 검색 보조 API.
- `ai/question/service/QuestionRecommendationServiceImpl.java`
  - 질문 금칙어 검사, intent 추출, 임베딩, Benefit RAG 검색, guard 필터링, LLM 후보 선택, 주변 매장 조회, grounded reason 생성을 담당.
- `ai/llm/service/OpenAIService.java`
  - guard를 통과한 후보 안에서 `benefitId`를 선택한다. 실패하거나 유효한 선택이 없으면 기존 RAG 후보 순서를 사용한다.
- `ai/question/index/QuestionIndexer.java`
  - `app.ai.questions.seed.enabled=true`일 때만 생성되는 오프라인 CSV seed 컴포넌트다.
  - 관리자용 `/api/v1/questions/search`, `/api/v1/questions/save` API는 seed 설정과 무관하게 유지한다.
- `ai/question/intent/QueryIntentExtractor.java`
  - carrier/grade, 목적 키워드, 카테고리 힌트, 제외 힌트, 위치 컨텍스트, confidence를 규칙 기반으로 추출.
- `ai/question/guard/BenefitCandidateGuard.java`
  - 후보가 통신사/등급/intent와 맞는지 필터링하고, 중복 제거 및 intent match score 기반 정렬 수행.

### 2.3 공통 Benefit RAG / 검색 패키지

- `ai/rag/service/EmbeddingServiceImpl.java`
  - OpenAI embedding API로 사용자 feature 또는 질문 intent text를 벡터화.
- `ai/rag/service/BenefitSearchServiceImpl.java`
  - Elasticsearch `benefit` 인덱스에서 KNN 검색 수행.
  - carrier, grade, active, businessType/useCase 조건을 ES filter와 사후 검증에 모두 적용.
  - ES 실패 또는 결과 없음 시 DB fallback 후보 생성.
- `recommend/dto/Candidate.java`
  - 개인화/질문형 추천이 공유하는 후보 DTO.
  - benefit/partner/policy/tier, category, carrier/grade, semantic score, rank score, candidate source, score components 포함.

## 3. 개인화 추천 흐름

```mermaid
sequenceDiagram
    participant Client
    participant Controller as RecommendationController
    participant Service as RecommendationServiceImpl
    participant Store as RecommendationPersistenceService
    participant Lock as RedisRecommendationGenerationLock
    participant Feature as UserFeatureServiceImpl
    participant RAG as OpenAIServiceImpl + BenefitSearchService
    participant Trace as RecommendationTraceRecorder

    Client->>Controller: GET /api/v1/recommendations?topK=...
    Controller->>Service: recommend(userId, topK)
    Service->>Store: source DB 최근 active batch 조회
    alt cache hit and no invalidating signal
        Store-->>Service: saved recommendations
        Service->>Service: 새 requestId/impressionId 부여
        Service->>Trace: recordCached(...)
        Service-->>Controller: cached recommendations
    else cache miss / refresh
        Service->>Lock: recommendation:generation:{userId} 획득
        Lock-->>Service: lease
        Service->>Store: source DB active batch 재확인
        alt 대기 중 다른 요청이 저장함
            Store-->>Service: saved recommendations
            Service->>Trace: recordCached(...)
        else 여전히 cache miss / refresh
            Service->>Feature: loadUserFeature(userId)
            Feature-->>Service: UserFeature
            Service->>RAG: vectorSearch(UserFeature, candidateSize)
            RAG-->>Service: Candidate list
            Service->>RAG: rerankAndExplain(UserFeature, candidates, topK)
            RAG-->>Service: Recommendations
            Service->>Service: requestId/impressionId/algorithmVersion 부여
            Service->>Store: 짧은 transaction으로 active batch 교체
            Service->>Trace: recordGenerated(...)
        end
        Service->>Lock: token 일치 시 lease 해제
        Service-->>Controller: cached or generated recommendations
    end
    Controller-->>Client: ApiResponse<List<Recommendations>>
```

### 3.1 캐시 정책

- `EXPIRED_DAYS = 1` 기준으로 최근 active 추천 batch를 찾는다.
- 최근 batch가 있고, 추천 이후 invalidating signal이 없으면 cache hit으로 반환한다.
- invalidating signal 후보:
  - Mongo log event: `click`, `detail`, `search`, `recommendation_click`, `search_result_click`, `benefit_detail_view`, `favorite_add`, `favorite_remove`, `benefit_use`, `impression`, `dismiss`, `skip`, `negative`, `negative_feedback`, `feedback_negative`, `not_interested`
  - Favorite 생성일 변경
  - User profile `lastModifiedDate` 변경
- cache hit 응답도 요청별 새 `requestId`와 `impressionId`를 부여하고 `cached_recommendation` fallback flag를 남긴다.
- cache miss는 사용자별 Redis single-flight lock을 획득한 뒤 source DB에서 다시 확인한다. 이 재확인은 replica lag 때문에 동일 추천을 중복 생성하는 상황을 막는다.
- lock lease는 90초, 대기는 최대 35초이며 대기 초과 또는 Redis 오류는 `RECOMMENDATION_GENERATION_BUSY`(HTTP 503)로 응답한다.
- MongoDB 행동 집계, OpenAI embedding, Elasticsearch, OpenAI chat 호출은 PostgreSQL transaction 밖에서 실행한다.
- `RecommendationPersistenceService#replaceActiveBatch`만 기존 active 비활성화와 신규 batch 저장을 하나의 짧은 transaction으로 묶는다.

### 3.2 UserFeature 생성

`UserFeatureServiceImpl`은 다음 신호를 조립한다.

| 신호 | 출처 | 현재 반영 방식 |
| --- | --- | --- |
| 통신사/등급 | `User.carrier`, `User.membershipGradeCode` | ES 후보 필터 및 LLM/embedding context에 사용 |
| 클릭/검색/상세 로그 | Mongo `logs` aggregation | partner affinity score 계산 |
| 즐겨찾기 | `FavoriteRepository.findByUserIdWithBenefitAndPartner` | partner affinity score 계산 |
| 노출 피로 | `impression` 로그 | 클릭/상세/즐겨찾기 없는 partner에 negative score 부여 |
| 부정 신호 | `favorite_remove`, `dismiss`, `skip`, `negative*` 로그 | negative score 및 tombstone partner 계산 |
| 위치 컨텍스트 | 특정 location event의 `param` | `KNOWN(...)` 또는 `UNKNOWN` 문자열로 embedding/LLM context에 포함 |

현재 코드상 `topCategories`, `benefitUsageCounts`, `categoryAffinityScores`는 빈 값으로 구성된다. 따라서 개인화 랭킹의 중심은 partner 단위 행동/즐겨찾기/부정 신호와 ES semantic score다.

### 3.3 후보 검색과 랭킹

1. `RecommendationServiceImpl#candidateSize(topK)`가 후보 개수를 계산한다.
   - `topK * 3`을 기본으로 하되 최소 10, 최대 20.
2. `OpenAIServiceImpl#vectorSearch`가 `BenefitSearchService.queryVector(carrier, grade, embedding, candidateSize)`를 호출한다.
3. `BenefitSearchServiceImpl`은 ES `benefit` 인덱스 KNN 검색을 수행한다.
   - `active=true`, carrier, grade 또는 all-grade 필터 적용.
   - ES 실패/빈 결과 시 DB fallback 후보 생성.
4. `OpenAIServiceImpl#deterministicRank`가 후보별 rank score를 계산한다.

현재 rank score 공식:

```text
rankScore = semanticScore * 20
          + behaviorAffinity
          + categoryAffinity * 0.5
          + groundedUserSignal
          - negativePartnerPenalty
          - tombstonePenalty
```

score component key 예:

- `semantic_similarity`
- `behavior_affinity`
- `category_affinity`
- `grounded_user_signal`
- `negative_partner_penalty`
- `tombstone_penalty`
- `source_es_vector`
- `source_db_fallback`

### 3.4 LLM 설명 및 fallback

- `OpenAIServiceImpl#rerankAndExplain`은 deterministic rank 상위 후보 최대 15개를 prompt에 넣는다.
- OpenAI chat completion은 JSON object 응답을 요구한다.
- LLM이 반환한 `partnerName`은 prompt 후보에 존재하는 partner만 허용된다.
- 중복 partner와 후보 밖 partner는 제거된다.
- 부족한 결과는 deterministic 후보 순서로 backfill된다.
- OpenAI 실패/timeout/파싱 실패 시 template fallback 추천을 반환한다.
- 응답 개수는 `MAX_RECOMMENDATION_COUNT = 5`로 제한된다. 컨트롤러/클라이언트의 기본 `topK=10`과 다르게 실제 생성 상한은 5다.

## 4. 개인화 추천 응답과 저장 모델

### 4.1 API 응답 DTO

`Recommendations` 응답 필드:

| 필드 | 설명 |
| --- | --- |
| `rank` | 표시 순위 |
| `partnerName` | 추천 제휴처명 |
| `reason` | 사용자에게 노출되는 추천 이유 |
| `imgUrl` | 제휴처 이미지 URL |
| `benefitIds` | 추천과 연결된 혜택 ID 목록 |
| `requestId` | 추천 요청 attribution ID |
| `impressionId` | 표시된 추천 item attribution ID |
| `candidateSource` | `es_vector`, `db_fallback`, `cached_recommendation`, `unknown` 등 |
| `algorithmVersion` | 현재 `personalized-es-quality-v1` |
| `fallbackFlags` | `openai_fallback`, `llm_backfill`, `cached_recommendation`, 빈 배열 등 |

`scoreComponents`는 DTO 내부에 있지만 `@JsonIgnore`라서 API 응답으로 노출하지 않고 rank trace 저장에 사용한다.

### 4.2 RDB 저장

- `recommendations`
  - 추천 결과 cache/history 저장.
  - 주요 필드: `user`, `ranking`, `partnerName`, `reason`, `imgUrl`, `cacheBatchId`, `requestId`, `impressionId`, `candidateSource`, `algorithmVersion`, `active`, `benefits`.
- `recommendation_benefits`
  - 추천과 혜택의 N:M 연결.
- `recommendation_rank_traces`
  - 요청 단위 trace 저장.
  - 주요 필드: `requestId`, `userId`, `serviceType`, `algorithmVersion`, `experimentArm`, `cacheStatus`, `invalidationReason`, `attributionComplete`, `traceJson`.

운영 환경은 `ddl-auto=validate`이므로 다음 SQL을 배포 전에 적용해야 한다.

- `src/main/resources/db/migration/V20260815_0003__add_recommendation_trace_attribution.sql`

## 5. Rank trace 구조

개인화 추천 요청 1회마다 `RecommendationRankTrace`가 JSON으로 저장된다.

| 필드 | 의미 |
| --- | --- |
| `requestId` | 요청 단위 ID |
| `serviceType` | `personalized_recommendation` |
| `algorithmVersion` | 추천 알고리즘 버전 |
| `experimentArm` | 현재 `personalized_es_quality_v1` |
| `candidateIds` | 최종 표시 전 후보 benefit ID 목록 |
| `candidateSources` | 후보별 source |
| `scoreComponents` | 후보별 점수 구성 요소 |
| `shownIds` | 사용자에게 반환한 benefit ID 목록 |
| `impressionIds` | shown item별 impression ID |
| `fallbackFlags` | shown item별 fallback 상태 |
| `latencyMs` | 현재 total latency 기록 |
| `privacyFlags` | `text_redacted`, `geo_bucketed` |

`RecommendationRankTrace#isAttributionComplete()`는 request/service/algorithm/candidate/source/score/shown/impression/fallback/latency/privacy 필드가 정렬되어 있는지 판단한다.

## 6. 질문형 추천 흐름

```mermaid
sequenceDiagram
    participant Client
    participant Controller as QuestionSearchController
    participant Service as QuestionRecommendationServiceImpl
    participant Intent as QueryIntentExtractor
    participant Embedding as EmbeddingService
    participant RAG as BenefitSearchService
    participant Guard as BenefitCandidateGuard
    participant LLM as OpenAIService
    participant Store as StoreService

    Client->>Controller: GET /api/v1/questions/recommend?question=&lat=&lng=&carrier=&grade=
    Controller->>Service: recommendByQuestion(question, lat, lng, carrier, grade)
    Service->>Service: ForbiddenWordService.censor(question)
    Service->>Intent: extract(question, carrier, grade, lat, lng)
    Intent-->>Service: QueryIntent
    Service->>Embedding: embed(intent.retrievalText())
    Embedding-->>Service: vector
    Service->>RAG: queryHybrid(intent carrier/grade, vector, retrievalText, 30, condition)
    RAG-->>Service: Candidate list
    Service->>Guard: filter(intent, candidates)
    Guard-->>Service: accepted candidates
    Service->>LLM: selectBenefitIds(question, intent, accepted candidates, limit)
    LLM-->>Service: selected benefit IDs
    Service->>Service: 유효한 선택이 없거나 호출 실패 시 RAG 후보 순서 사용
    loop selected benefit candidates
        Service->>Store: findNearbyByBenefitCandidate(...)
    end
    Store-->>Service: nearby stores
    Service->>Service: deterministic groundedReason(...)
    Service-->>Controller: RecommendationResponse(reason, partners)
    Controller-->>Client: ApiResponse<RecommendationResponse>
```

### 6.1 질문 intent 추출

`QueryIntentExtractor`는 자연어 질문을 규칙 기반으로 분석한다.

- carrier 추론: SKT/KT/LGU 키워드.
- grade 추론: VIP/VVIP/GOLD/SILVER/BASIC 등 carrier별 grade 키워드.
- purpose keyword: 더위, 시원한 장소, 카페/디저트/음료, 영화, 가족, 데이트, 외식, 혜택 등.
- category hint: 카페, 디저트, 영화, 쇼핑, 워터, 키즈, 레스토랑 등.
- exclusion: 상담, 결혼, 심리, 정비소, 학원 등 false route 방지용 힌트.
- location context: lat/lng가 유효하면 `KNOWN`, 아니면 `UNKNOWN`.
- confidence: carrier/grade/purpose/category 힌트 존재 여부로 계산.

### 6.2 질문형 후보 검색과 guard

- 질문형 추천은 현재 운영 경로에서 `questions` 인덱스/CSV memory를 사용하지 않고 Benefit RAG 후보만 조회한다.
- retrieval 후보 수는 `BENEFIT_RETRIEVAL_CANDIDATES = 30`.
- `searchCondition(intent)`는 purpose keyword에 따라 required/excluded business type과 use case를 구성한다.
- `BenefitCandidateGuard`는 다음 기준으로 후보를 필터링한다.
  - partnerName 존재 여부.
  - carrier/grade 일치 또는 all-grade 허용.
  - category hint와의 positive match.
  - exclusion과 충돌 여부.
  - benefitId/partnerId/name 기반 중복 제거.
- guard 통과 후보 안에서 `OpenAIService.selectBenefitIds`가 최대 8개의 혜택 ID를 선택한다. 실패하거나 유효한 선택이 없으면 기존 RAG 후보 순서를 사용한다.
- 선택된 혜택 후보별로 `StoreService.findNearbyByBenefitCandidate`를 호출해 주변 매장을 찾는다.
- 반환 partner는 최대 `MAX_PARTNER_CANDIDATES = 5`개다.

### 6.3 질문형 이유 생성

LLM은 후보 선택에 사용하고, 최종 이유는 `groundedReason(...)`이 실제 반환 후보와 추출된 의도로 결정론적 문장을 만든다. 과거 `categorize`, `generateReasons` 메서드와 외부 프롬프트 파일 로딩은 제거되어 시작 시 별도 프롬프트 파일이나 `/app/prompts` 마운트가 필요하지 않다.

- 사용자 질문/intent/category/stores/partnerNames만 사용한다.
- partner별 첫 번째 tier benefit context를 bullet line으로 표시한다.
- 후보가 없으면 `NO_STORE_FOUND` 예외를 반환한다.

## 7. Elasticsearch / DB fallback 구조

`BenefitSearchServiceImpl`의 검색 계층:

1. 사용자 feature 또는 질문 intent text를 embedding vector로 만든다.
2. ES `benefit` 인덱스에서 KNN 검색한다.
3. ES hit에는 `benefitId`, `policyId`, `tierBenefitId`, metadata, score가 포함되어야 한다.
4. DB에서 Benefit/Partner/Policy/TierBenefit을 batch 조회한다. ES policy/tier ID의 소유 관계·활성·통신사·등급을 확인하고 현재 DB 내용으로 `Candidate`를 만든다.
5. ES I/O 및 runtime 오류(404/503 포함), 또는 유효 후보가 없으면 DB fallback 후보를 만든다. DB hydration 실패는 ES 오류로 삼키지 않는다.
6. fallback 후보는 `candidateSource = db_fallback`, `semanticScore = 0.0`, `source_db_fallback = 1.0` score component를 가진다.

RAG 동기화는 원천 혜택 200개 단위로 policy/tier를 조회해 transaction 안에서 문서 snapshot을 만든다. `contentHash`는 embedding version과 검색 텍스트로 계산하며, 같은 hash/version의 벡터를 재사용해 메타데이터 변경을 반영한다. 최초 hash 식 전환 시 기존 문서는 한 번 재임베딩된다. ES 문서 조회 실패 시 추가 임베딩 호출을 생략한다.

개인화 `rerankAndExplain`은 후보가 없으면 LLM을 호출하지 않는다.

## 8. 행동 로그와 추천 feedback loop

현재 행동 로그는 Mongo `logs` 컬렉션의 `LogDocument`에 저장된다.

주요 필드:

- `userId`
- `event`
- `benefitId`
- `benefitName`
- `partnerId`
- `partnerName`
- `path`
- `param`
- `loggingAt`

로그 생성 경로:

- `LoggingInterceptor`: benefit detail류 request click 로그를 기존 bounded async batch logger로 제출. Mongo 실패와 제출 실패를 요청과 격리.
- `BenefitLogAdvice`: benefit 검색/상세 응답 기반 `search`, `detail` 로그.
- `FavoriteServiceImpl`: DB commit 후 `favorite_add`, `favorite_remove` 로그를 제출. 삭제는 잠금 조회한 실제 즐겨찾기만 대상으로 하므로 재시도·중복 ID·rollback이 허위 부정 신호를 만들지 않음.

개인화 추천은 `CustomLogRepositoryImpl`의 단일 facet aggregation으로 11개 event의 partnerName 순위를 읽어 feature를 만든다. event별 limit과 기존 점수 가중치를 유지하고, 같은 빈도의 partner는 이름으로 순서를 고정한다. 최신 위치 문맥은 별도 조회한다.

## 9. 현재 아키텍처의 명시적 한계

이 섹션은 현재 구조를 정확히 이해하기 위한 제약이다.

1. 개인화 추천 응답 개수 상한은 실제로 5개다.
   - API 기본 `topK=10`과 다르다.
2. 개인화 추천의 category affinity와 benefit usage count는 현재 빈 값이다.
   - 랭킹은 partner affinity, negative partner score, ES semantic score 중심이다.
3. 질문형 추천은 현재 개인화 rank trace 저장 흐름에 연결되어 있지 않다.
   - trace contract 문서는 question lane까지 포함하지만 구현된 `RecommendationTraceRecorder`는 개인화 추천 경로에서 사용된다.
4. 질문형 추천은 주변 매장 조회를 partner 후보별로 반복 호출한다.
5. canonical recommendation event 모델과 enum은 `src/test/java`의 계약 검증 fixture이며, 현재 이벤트 mart 저장소로 직접 적재하는 구현은 없다.
   - 현재 새로 연결된 것은 개인화 추천의 rank trace RDB 저장이다.
6. 운영 DB에는 `recommendation_trace_attribution.sql` 적용이 선행되어야 새 trace/attribution 컬럼을 사용할 수 있다.

## 10. 주요 코드 색인

| 영역 | 파일 |
| --- | --- |
| 개인화 추천 API | `src/main/java/com/itplace/userapi/recommend/controller/RecommendationController.java` |
| 개인화 추천 orchestration | `src/main/java/com/itplace/userapi/recommend/service/RecommendationServiceImpl.java` |
| 사용자 feature 생성 | `src/main/java/com/itplace/userapi/recommend/service/UserFeatureServiceImpl.java` |
| 개인화 후보 랭킹/LLM/fallback | `src/main/java/com/itplace/userapi/recommend/service/OpenAIServiceImpl.java` |
| 추천 응답 DTO | `src/main/java/com/itplace/userapi/recommend/dto/response/Recommendations.java` |
| 추천 저장 엔티티 | `src/main/java/com/itplace/userapi/recommend/entity/Recommendation.java` |
| rank trace 저장 | `src/main/java/com/itplace/userapi/recommend/service/RecommendationTraceRecorder.java` |
| rank trace 엔티티 | `src/main/java/com/itplace/userapi/recommend/entity/RecommendationRankTraceEntity.java` |
| trace contract 모델 | `src/main/java/com/itplace/userapi/recommend/trace/RecommendationRankTrace.java` |
| 질문형 추천 API | `src/main/java/com/itplace/userapi/ai/question/controller/QuestionSearchController.java` |
| 질문형 추천 orchestration | `src/main/java/com/itplace/userapi/ai/question/service/QuestionRecommendationServiceImpl.java` |
| 질문 intent 추출 | `src/main/java/com/itplace/userapi/ai/question/intent/QueryIntentExtractor.java` |
| 질문 후보 guard | `src/main/java/com/itplace/userapi/ai/question/guard/BenefitCandidateGuard.java` |
| Benefit RAG 검색 | `src/main/java/com/itplace/userapi/ai/rag/service/BenefitSearchServiceImpl.java` |
| 문서화된 trace 계약 | `docs/recommendation-event-rank-trace-contract.md` |
| DB migration | `src/main/resources/db/migration/V20260815_0003__add_recommendation_trace_attribution.sql` |
