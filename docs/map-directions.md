# Store directions API

## Contract

`POST /api/v1/maps/stores/{storeId}/directions` calculates a route preview from a user-selected origin to the active store location. The caller invokes it only after the user chooses a mode or origin; map panning does not trigger requests. This endpoint is public and accepts a request without a CSRF token because it calculates a route and does not mutate application data. CORS still applies. Responses use the existing `ApiResponse` envelope and set `Cache-Control: no-store` because the origin can be precise location data.

Request body:

```json
{
  "mode": "WALK",
  "origin": { "lat": 37.5665, "lng": 126.9780 }
}
```

`mode` is `WALK`, `TRANSIT`, or `CAR`. Latitude must be in `[-90, 90]`; longitude must be in `[-180, 180]`. The destination is looked up by `storeId` on the server and must be active. Unknown or inactive stores return the existing `STORE_NOT_FOUND` 404 response.

Successful data follows this shape (enclosed by `ApiResponse`):

```json
{
  "mode": "WALK",
  "origin": { "lat": 37.5665, "lng": 126.978 },
  "destination": { "storeId": 42, "name": "Example store", "lat": 37.57, "lng": 126.98 },
  "routes": [
    {
      "id": "walk-1",
      "totalDistanceMeters": 900,
      "totalDurationSeconds": 720,
      "tollFareWon": null,
      "segments": [
        {
          "mode": "WALK",
          "label": null,
          "distanceMeters": 120,
          "durationSeconds": 90,
          "geometry": [
            { "lat": 37.5665, "lng": 126.978 },
            { "lat": 37.567, "lng": 126.9785 }
          ]
        }
      ]
    }
  ]
}
```

Distances are meters and durations are seconds. Provider coordinates arrive as longitude/latitude (`x`,`y`) and are converted to API `lat`,`lng`. Car geometry's flat alternating `vertexes` are parsed as longitude, latitude pairs. Transit keeps each provider step as its own segment; the API never draws a straight line across gaps between walking and transit geometries. At most three provider routes are returned in provider order. `tollFareWon` is nullable and is populated only when the provider supplies a valid toll value. An explicitly documented no-route response is `200` with `routes: []`; HTTP errors, invalid provider payloads, or missing route geometry are returned as errors rather than as an empty route list.

## Provider and configuration

The server reuses `KAKAO_REST_API_KEY` (`kakao.local.rest-api-key`). Walking and public transit use Kakao Map REST routing endpoints; car routing uses Kakao Mobility's standard `/v1/directions` endpoint, not the affiliate endpoint. Provider requests use server-side credentials and do not log credentials, request URLs, or coordinates.

Relevant optional environment overrides are:

| Variable | Default | Purpose |
| --- | --- | --- |
| `KAKAO_DIRECTIONS_MAP_BASE_URL` | `https://dapi.kakao.com` | Walking and transit provider base URL |
| `KAKAO_DIRECTIONS_CAR_BASE_URL` | `https://apis-navi.kakaomobility.com` | Car provider base URL |
| `KAKAO_DIRECTIONS_CONNECT_TIMEOUT` | `2s` | Provider connection timeout |
| `KAKAO_DIRECTIONS_READ_TIMEOUT` | `6s` | Provider response timeout |
| `KAKAO_DIRECTIONS_RATE_LIMIT_PER_MINUTE` | `120` | Platform-wide provider safety cap, not a per-user allowance |

## Search and free-coordinate destinations

`POST /api/v1/maps/locations/search` resolves a typed candidate before a client uses coordinates. The client sends the submitted query, never provider credentials:

```json
{"query":"서울역","center":{"lat":37.5665,"lng":126.9780}}
```

The query must be 2–100 characters after trimming. `center` is optional and only influences place-result sorting; it is not a radius filter. The response is `ApiResponse.data = { "locations": [...], "partial": false }`, with at most ten interleaved candidates. `ADDRESS` candidates come from Kakao Local address search; `PLACE` candidates come from keyword search, including place or station names where Kakao has a matching record. Address results use a generated request-scoped ID; place results use Kakao's place ID. Candidate display names are capped at 100 Java characters to match the generic route request limit. Candidates are deduplicated only when their normalized names and exact coordinates match, so separate stores at one address remain selectable. Kakao's `x` is longitude and `y` is latitude; the API converts these to `lng` and `lat`.

If one search fails while the other succeeds, successful candidates are returned with `partial: true`, including an empty list when the successful search found nothing. The client must preserve that flag so an upstream partial failure is not presented as a confirmed no-results response. If both providers fail, the API returns a provider error rather than an empty result. Search uses the same server-side REST key as reverse geocoding. Query text, provider response bodies, coordinates, and credentials are not logged. Search responses use `Cache-Control: no-store`.

Search has its own Redis-backed platform-wide cap of 240 requests per minute by default (`KAKAO_LOCAL_SEARCH_RATE_LIMIT_PER_MINUTE`); Redis errors fail closed with 503, and the shared cap returns 429 with `Retry-After: 60`. It is independent of the directions cap. Both limits are global safeguards, not per-user allowances.

The coordinate-based endpoint `POST /api/v1/maps/directions` accepts the same routing mode and origin as the store endpoint, plus a selected destination:

```json
{
  "mode":"WALK",
  "origin":{"lat":37.5665,"lng":126.9780},
  "destination":{"lat":37.5700,"lng":126.9800,"name":"도착 후보"}
}
```

`destination.name` is optional and limited to 100 characters; an absent or blank name is returned as `도착지`. Its response uses the same route parser and `ApiResponse` contract as the store endpoint, with `destination.storeId: null`. The existing store-specific endpoint continues to resolve only active stores and returns their numeric `storeId`. Both directions endpoints share the same global directions budget. All three POST endpoints are exact CSRF exceptions for guest/native callers and set `Cache-Control: no-store`; they do not modify application data.

The endpoint uses the existing Redis rate-limit store. The cap is global because this API deployment's trusted client-IP forwarding chain is not defined in this repository; it does not trust caller-supplied `X-Forwarded-For`. Set the cap based on the deployed traffic and provider quota. Redis failure fails closed with 503. Exceeding the shared provider cap returns 429 with a retry-later message. This cap is a provider budget guard, not individualized abuse protection.

## Error mapping

All errors use the existing `ApiResponse` error envelope.

| HTTP | Code | Meaning |
| --- | --- | --- |
| 400 | `DIRECTIONS_INVALID_INPUT` | Same origin/destination or invalid coordinates |
| 404 | `STORE_NOT_FOUND` | Store does not exist or is inactive |
| 429 | `DIRECTIONS_RATE_LIMITED` | Shared platform provider cap reached; includes `Retry-After: 60` |
| 502 | `DIRECTIONS_PROVIDER_ERROR` | Provider rejection other than auth/quota, malformed response, or unusable route geometry |
| 503 | `DIRECTIONS_PROVIDER_UNAVAILABLE` | Key missing, provider auth/quota/server failure, or Redis limiter unavailable |
| 504 | `DIRECTIONS_PROVIDER_TIMEOUT` | Provider request timed out |

## Marker view events and popularity

`POST /api/v1/maps/stores/{storeId}/view` records a deduplicated map-card opening. Clients call it only after an explicit tap selects one store and the benefit card opens; cluster taps, automatic selection, and failed preview loads are not views. It accepts no body. An authenticated user is identified from the current principal. An anonymous caller must send a UUID v4 in `X-Map-View-Session`; this is an analytics deduplication key, not an authentication token, and clients should keep it only for the current app runtime or browser tab. The database stores a hash, not the raw UUID. The endpoint returns the normal success envelope with `data: null`; duplicate events are also successful. Responses are `no-store`.

The server records at most one event per user (or anonymous session), partner, and Asia/Seoul calendar day. Partner eligibility is checked at write time against active stores and active benefits with an active policy whose publication status is null or `APPROVED`. Events are counted for today and the previous six Seoul calendar dates. Retention removes events older than at least 30 days. These counts mean deduplicated map-card openings, not unique people or benefit use; anonymous sessions can change when an app runtime or browser tab restarts.

`GET /api/v1/benefits/partners?sort=POPULARITY` now orders eligible partners by seven-day map-card openings, then eligible current favorite rows, then the existing partner-name and ID tie-breaks. Its partner DTO includes numeric `mapViewCount7d` and `favoriteCount` fields, including zero counts; zero-count partners remain in the list. The legacy individual-benefit `GET /api/v1/benefits` endpoint retains its prior favorite-count ordering and `FAVORITE`/`FAVORITES` aliases. Its `POPULARITY` therefore still means individual benefit favorites, not recent map views.

The view endpoint uses the shared Redis-backed global rate-limit store. The default cap is 6,000 events per minute across the deployment and is configurable through `app.map.partner-view-rate-limit-per-minute`; it is a platform safety cap, not per-user abuse protection. Redis failures fail closed with 503. Anonymous requests require the custom header to be included in CORS preflight. Only this exact POST route is exempt from CSRF because it records analytics and is callable by guests.

Verification is local/fixture based; tests do not create events in the persistent development database. The PostgreSQL integration tests use disposable Testcontainers databases for deduplication, concurrency, eligibility, and ranking.

Validation is fixture-backed and must not call a billable provider. Run focused tests with:

```sh
./gradlew test --no-daemon \
  --tests 'com.itplace.userapi.map.service.MapDirectionsServiceTest' \
  --tests 'com.itplace.userapi.map.client.KakaoDirectionsClientTest' \
  --tests 'com.itplace.userapi.map.service.MapDirectionsRateLimiterTest' \
  --tests 'com.itplace.userapi.security.config.SecurityConfigCsrfTest' \
  --tests 'com.itplace.userapi.security.config.SecurityConfigAuthorizationRulesTest'
```
