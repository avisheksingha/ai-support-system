# Senior Engineering Self-Audit: ai-support-system

**Audit Date:** 2026-12-02  
**Target:** `ai-support-system` (V1.0)  
**Scope:** Full-repository read-only engineering audit across 12 modules (`aisupport-parent`, `common-library`, `discovery-service`, `api-gateway`, `auth-service`, `ticket-service`, `ai-analysis-service`, `routing-service`, `rag-service`, `ai-orchestration-service`, `ai-support-dashboard`, `infra`).

## 1. Executive Summary

The platform compiles and passes its unit test suite across all 10 Maven modules (`81` tests run, `0` failures, `0` errors, `5` skipped `@SpringBootTest` context tests). The core architectural spine—Gateway JWT validation, Outbox persistence in the ticket transaction, `ErrorHandlingDeserializer` on Kafka consumers, `@Version` optimistic locking on `Ticket`, and pgvector HNSW indexing—is sound and thoughtfully constructed for a solo V1 platform.

However, the audit identified **23 concrete findings** across security, reliability, architecture drift, and operational readiness:

| Severity | Count | Summary |
| -------- | ----: | ------- |
| S1       |     3 | Unauthenticated gateway `*-docs/**` rewrite bypass; hardcoded Gemini API key in git history; stale vector chunks retained on article content updates |
| S2       |    10 | Resilience4j `TimeLimiter` dead config + missing HTTP client timeouts + broken `@CircuitBreaker`/`@Retry` fallback interaction; unguarded outbox poller race + long `@Transactional` Kafka loop; missing Kafka DLQ; `ai-orchestration-service` hexagonal boundary violations and correlation-keyed idempotency; `TicketOrchestrated` partial-state transition failure; unbounded ticket list endpoints; `rag-service` `/api/internal/**` `permitAll()` + swallowed `FAILED` status; wildcard CORS with credentials; missing refresh-token reuse detection |
| S3       |     7 | Missing `RestClient` correlation ID propagation; copy-pasted `CorrelationIdFilter`, `OutboxEventPublisher`, `SecurityConfig`, `GlobalExceptionHandler`, and Kafka YAML with drift; hardcoded routing fallbacks; Spring Boot `4.0.0-M2` milestone pin in `aisupport-parent` |
| S4       |     3 | Missing `ai-orchestration-service` in CI Docker build; `common-library` tests skipped in CI; README badge/env documentation drift |

### Top Five Findings

1. **S1 — Unauthenticated API Bypass via `*-docs/**` Gateway Rewrite (`api-gateway`):** `JwtAuthenticationFilter` whitelists `/ticket-docs/**` (and five other `*-docs/**` prefixes) as public and returns early without stripping `X-User-Id` or `X-User-Role`, while `GatewayRoutingConfig` rewrites `/ticket-docs/(?<segment>.*)` directly to `/${segment}` on downstream services. Any unauthenticated caller can reach protected endpoints (e.g., `/ticket-docs/api/v1/tickets`) with spoofed `ADMIN` headers.
2. **S1 — Hardcoded Google Gemini API Key in Git History (`.git`):** Commits `2e2300b` and `6f1ebbe` contain a real-format Google API key (`AIzaSy...Ct5A`) in committed configuration. Although removed from `HEAD`, the credential remains permanently recoverable in git history until rotated and purged.
3. **S2 — Non-Functional `TimeLimiter`, Missing `RestClient` Timeouts, and Broken `CircuitBreaker`/`Retry` Composition (`ai-orchestration-service`):** `timelimiter` properties are configured in `application-local.properties`, but `ResilientAnalysisClient` is synchronous without `@TimeLimiter` and `RestClientConfig` sets no connect/read timeouts. Furthermore, placing `fallbackMethod` on both `@CircuitBreaker` and `@Retry` causes the inner aspect to swallow exceptions and return `Result.failure(...)`, preventing the outer aspect from either retrying or tripping the circuit.
4. **S2 — Multi-Instance Outbox Race and Long `@Transactional` Kafka Loop (`ticket-service` and peers):** `OutboxEventPublisher.publishEvents()` polls `PENDING` and `FAILED` rows without `FOR UPDATE SKIP LOCKED` or distributed locking, and holds a single `@Transactional` DB connection while performing up to 50 synchronous `kafkaTemplate.send(...).get(5, TimeUnit.SECONDS)` calls.
5. **S2 — Hexagonal Boundary Erosion and Correlation-Keyed Idempotency (`ai-orchestration-service`):** Over 50 classes in `application` import `infrastructure` persistence/web/client types directly (including `WorkflowEngineImpl`), and workflow idempotency is keyed on `correlationId` with a hardcoded version `1` rather than an immutable event/ticket key.

---

## 2. Audit Method

### Phases Executed

1. **Phase 0 (Ground Truth):** Compiled all Maven modules, executed the full Maven test suite, validated `infra/docker-compose.yml`, and scanned git history for secrets and commit conventions.
2. **Phase 1 (Claim Verification):** Audited every major architectural claim in `README.md`, `OVERVIEW.md`, and `ARCHITECTURE.md` against source code.
3. **Phase 2 (Per-Module Deep Dive):** Inspected security, persistence, messaging, resilience, and configuration across all 12 modules.
4. **Phase 3 (Cross-Cutting & Redundancy Sweep):** Audited exception shapes, correlation ID propagation, transaction boundaries, schema management, dependency pins, and duplicated boilerplate.
5. **Phase 4 (Tests & CI Quality):** Evaluated test counts, skipped tests, assertion depth, CI workflow coverage, and documentation consistency.

### Commands Run

- `.\aisupport-parent\mvnw.cmd -B -ntp -f aisupport-parent\pom.xml -q -DskipTests compile` (exit `0`)
- `.\aisupport-parent\mvnw.cmd -B -ntp -f aisupport-parent\pom.xml test` (exit `0`)
- `docker-compose -f infra/docker-compose.yml config --quiet` (exit `0`)
- `git log --all -- .env`, `git log --all -S "AIza" --oneline`, `git log -n 30 --format="%h %s"`

### Stated Limitations

- **No live infrastructure:** PostgreSQL, Apache Kafka, and Google GenAI / Vertex AI were not started during this audit. Runtime behavior of `@SpringBootTest` application contexts (five of which are skipped in unit test runs), Flyway/Hibernate DDL execution, and live `pgvector` queries could not be executed.
- **No `npm test` / `npm run build` executed:** Frontend (`ai-support-dashboard`) was audited via static inspection of API client, token management, and environment usage.
- **Spring Boot 4.2.0 / Spring Cloud 2026.0.0 / Spring AI 2.1.0:** Version-specific deprecations beyond observed POMs and Java imports are marked **UNVERIFIED** where framework release notes were not consulted.

---

## 3. Claims vs Reality

| Claim                                                          | Status    | Evidence                                                                                                                    | Gap / Reality                                                                                                                               |
| -------------------------------------------------------------- | --------- | --------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------- |
| Transactional Outbox Pattern for reliable Kafka publishing     | VERIFIED  | `ticket-service/.../TicketService.java:70,112-117`, `OutboxEventService.java:22-40`, `OutboxEventPublisher.java:42-94`      | Outbox write is atomic with ticket persistence, but the `@Scheduled` poller lacks `SKIP LOCKED` and wraps 50 blocking Kafka sends in one TX |
| Circuit breakers with Resilience4j across services             | PARTIAL   | `ai-orchestration-service/.../ResilientAnalysisClient.java:26-41`, `ai-analysis-service/.../GoogleGenAiChatProvider.java:40` | `routing-service/pom.xml:95` declares Resilience4j but never uses it; `TimeLimiter` config in orchestrator is unused; double fallback breaks |
| JWT with rotating refresh tokens                               | VERIFIED  | `auth-service/.../AuthService.java:81-97`, `JwtService.java:94-119`, `RefreshToken.java:40-51`                              | Atomic pessimistic lock (`findByTokenForUpdate`) and SHA-256 hashing work, but hard-delete prevents stolen-token reuse detection            |
| Gateway validates every JWT and strips spoofed headers         | PARTIAL   | `api-gateway/.../JwtAuthenticationFilter.java:48-56,89-94,124-139`                                                          | Strips headers on authenticated routes, but skips stripping on public routes and exposes `*-docs/**` rewrite bypass                         |
| Correlation IDs propagated via MDC, HTTP, and Kafka            | PARTIAL   | `ticket-service/.../OutboxEventPublisher.java:71-87`, `TicketOrchestratedConsumer.java:34-37`                               | Propagated across Kafka headers, but `ai-orchestration-service` `RestClient` does not forward `X-Correlation-Id` on outgoing REST calls     |
| Near-expiry `X-Access-Token-Refresh: true` mechanism           | VERIFIED  | `api-gateway/.../JwtAuthenticationFilter.java:115-122`, `CorsConfig.java:33`, `ai-support-dashboard/src/lib/api-client.ts:62` | Implemented end-to-end in gateway, CORS exposed headers, and Axios response interceptor                                                     |
| CI/CD, CodeQL, and Dependabot configured                       | PARTIAL   | `.github/workflows/ci-cd.yml:23-131`, `.github/dependabot.yml:1-40`                                                         | `ci-cd.yml` and `dependabot.yml` exist; `common-library` tests are skipped (`-DskipTests`); `ai-orchestration-service` omitted from Docker  |
| Orchestrator uses strict Hexagonal Architecture                | NOT FOUND | `ai-orchestration-service/.../WorkflowEngineImpl.java:17-20`                                                                | 50+ files in `application` import `infrastructure` persistence, web, and client classes directly                                            |

---

## 4. Findings by Module

### `api-gateway`

#### [S1] Unauthenticated Auth Bypass and Header Spoofing via `*-docs/**` Rewrite Routes

- **Location:** `api-gateway/src/main/java/com/aisupport/gateway/filter/JwtAuthenticationFilter.java:48-56,92-94` and `api-gateway/src/main/java/com/aisupport/gateway/config/GatewayRoutingConfig.java:58-75`
- **Evidence:**

```java
private static final List<String> SERVICE_SPECIFIC_PUBLIC_ENDPOINTS = List.of(
        "/auth-docs/**", "/ticket-docs/**", "/analysis-docs/**", ... "/ws/**"
);
...
if (isPublic) {
    return chain.filter(exchange);
}
```

```java
.route("ticket-docs", r -> r.path("/ticket-docs/**")
    .filters(f -> f.rewritePath("/ticket-docs/(?<segment>.*)", REWRITE_REPLACEMENT))
    .uri(ticketServiceUrl))
```

- **Impact:** Any unauthenticated caller can send requests such as `GET /ticket-docs/api/v1/tickets` or `DELETE /rag-docs/api/internal/rag/articles/1` with forged `X-User-Id` and `X-User-Role: ADMIN` headers. `JwtAuthenticationFilter` skips both JWT validation and identity-header stripping on public routes, and `GatewayRoutingConfig` rewrites the prefix directly to the downstream service path.
- **Fix:** Restrict `SERVICE_SPECIFIC_PUBLIC_ENDPOINTS` and the `*-docs` routes strictly to exact OpenAPI paths (`/*/v3/api-docs` and `/*/swagger-ui/**`) rather than `/**`, and strip `X-User-Id`, `X-User-Role`, `X-User-Email`, and `X-User-Name` unconditionally at the start of `JwtAuthenticationFilter.filter()` before the `isPublic` branch.

#### [S2] Wildcard CORS Origin Combined with `allowCredentials(true)`

- **Location:** `api-gateway/src/main/java/com/aisupport/gateway/config/CorsConfig.java:21,30`
- **Evidence:**

```java
corsConfig.setAllowedOriginPatterns(List.of("*")); // NOSONAR: Wildcard cors is intended for this development stage.
...
corsConfig.setAllowCredentials(true);
```

- **Impact:** Allows any third-party origin to make credentialed cross-origin requests and read responses, ignoring `CORS_ALLOWED_ORIGINS` defined in `.env.example`.
- **Fix:** Inject `${CORS_ALLOWED_ORIGINS:http://localhost:5173}` as a comma-separated list into `CorsConfig` and pass it to `setAllowedOriginPatterns(...)`.

#### [S2] Empty 401 Response Body on Gateway Auth Failures

- **Location:** `api-gateway/src/main/java/com/aisupport/gateway/filter/JwtAuthenticationFilter.java:153-161`
- **Evidence:**

```java
private Mono<Void> onError(ServerWebExchange exchange, String message, HttpStatus status) {
    log.warn("Authentication failed: {} ({})", message, status.value());
    ServerHttpResponse response = exchange.getResponse();
    response.setStatusCode(status);
    return response.setComplete();
}
```

- **Impact:** Clients receive an empty body on `401 Unauthorized` instead of the platform's `ErrorResponse` JSON contract, forcing frontend callers to handle gateway 401s differently from backend 401s.
- **Fix:** Serialize an `ErrorResponse` JSON payload with `MediaType.APPLICATION_JSON` into `response.bufferFactory().wrap(...)` and return `response.writeWith(...)`.

#### [S3] `CorrelationIdFilter` Overwrites Inbound IDs and Omits Response Header

- **Location:** `api-gateway/src/main/java/com/aisupport/gateway/filter/CorrelationIdFilter.java:23-31`
- **Evidence:**

```java
String correlationId = UUID.randomUUID().toString();
ServerWebExchange mutatedExchange = exchange.mutate()
        .request(exchange.getRequest().mutate()
                .header(CORRELATION_ID_HEADER, correlationId)
                .build())
        .build();
```

- **Impact:** Discards any `X-Correlation-Id` sent by the dashboard (`api-client.ts:33` generates one per request) and never echoes it on the HTTP response.
- **Fix:** Read `exchange.getRequest().getHeaders().getFirst(CORRELATION_ID_HEADER)` first, generate a UUID only when absent/blank, and set the header on `exchange.getResponse().getHeaders()`.

---

### `auth-service`

#### [S2] Refresh Token Rotation Hard-Deletes Old Tokens, Preventing Reuse Detection

- **Location:** `auth-service/src/main/java/com/aisupport/auth/service/AuthService.java:92-94` and `auth-service/src/main/java/com/aisupport/auth/entity/RefreshToken.java:50-51`
- **Evidence:**

```java
refreshTokenRepository.delete(oldToken);
refreshTokenRepository.flush();
return buildAuthResponse(user);
```

- **Impact:** Although `RefreshToken` defines a `revoked` boolean column, `refresh()` hard-deletes rotated tokens. If a stolen refresh token is replayed after rotation, `findByTokenForUpdate` finds nothing and returns `401` without revoking the legitimate user's active token family. Additionally, `JwtService.verifyRefreshTokenExpiration` (`JwtService.java:131-133`) calls `refreshTokenRepository.delete(token)` right before throwing `TokenExpiredException`, which rolls back the `@Transactional` delete.
- **Fix:** Mark rotated tokens `revoked = true` (with a `familyId` or `replacedBy` reference) instead of deleting them; on replay of an already-revoked token, revoke all tokens for that user (`deleteAllByUserId` or mark family revoked) in a non-rolling-back transaction.

#### [S2] Missing Issuer, Audience, and Clock Skew in JWT Generation and Validation

- **Location:** `auth-service/src/main/java/com/aisupport/auth/service/JwtService.java:76-86` and `common-library/src/main/java/com/aisupport/common/security/JwtUtil.java:62-68,70-77`
- **Evidence:**

```java
return Jwts.parser()
        .verifyWith(key)
        .build()
        .parseSignedClaims(token)
        .getPayload();
```

- **Impact:** Tokens lack `iss` and `aud` claims, and `JwtUtil` configures zero clock skew. Furthermore, `JwtAuthenticationFilter` calls `isTokenValid`, `extractExpiration`, `extractUserId`, `extractRole`, `extractEmail`, and `extractName`, parsing and verifying the HMAC signature seven times per request.
- **Fix:** Add `.issuer("ai-support-auth")` and `.audience().add("ai-support-api")` in `JwtService`, enforce `.requireIssuer(...)`, `.requireAudience(...)`, and `.clockSkewSeconds(30)` in `JwtUtil`, and expose a single `parseClaims(token)` method for `JwtAuthenticationFilter`.

#### [S3] Concurrent Registration Race Returns HTTP 500 Instead of 409

- **Location:** `auth-service/src/main/java/com/aisupport/auth/service/AuthService.java:43-54` and `auth-service/src/main/java/com/aisupport/auth/exception/GlobalExceptionHandler.java:54-60`
- **Evidence:**

```java
if (userRepository.existsByEmail(request.getEmail())) {
    throw new AuthException(HttpStatus.CONFLICT, "Email is already in use");
}
```

- **Impact:** Under concurrent registration requests for the same email, the DB `unique = true` constraint on `User.email` raises `DataIntegrityViolationException`, which is not handled in `GlobalExceptionHandler` and surfaces as `500 Internal Server Error`.
- **Fix:** Add a `@ExceptionHandler(DataIntegrityViolationException.class)` in `auth-service`'s `GlobalExceptionHandler` returning `409 Conflict`.

#### [S3] No Rate Limiting on `/login` or `/register` and Missing Max Password Length

- **Location:** `auth-service/src/main/java/com/aisupport/auth/dto/request/RegisterRequest.java:30`
- **Evidence:**

```java
@Size(min = 8, message = "Password must be at least 8 characters long")
private String password;
```

- **Impact:** Unbounded password length allows oversized payloads into `BCryptPasswordEncoder(12)` (which silently truncates at 72 bytes), and the lack of login/register rate limiting permits credential-stuffing or BCrypt CPU exhaustion.
- **Fix:** Add `max = 72` to `@Size` on password fields and add gateway or bucketed rate limiting on `/api/v1/auth/login` and `/api/v1/auth/register`.

---

### `ticket-service`

#### [S2] Outbox Poller Lacks `SKIP LOCKED` and Holds DB Connection During 50 Synchronous Kafka Sends

- **Location:** `ticket-service/src/main/java/com/aisupport/ticket/outbox/OutboxEventPublisher.java:42-64,89`
- **Evidence:**

```java
@Scheduled(fixedDelay = 2000)
@Transactional
public void publishEvents() {
    List<OutboxEvent> candidates = new ArrayList<>();
    candidates.addAll(repository.findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING));
...
    kafkaTemplate.send(producerRecord).get(5, TimeUnit.SECONDS);
```

- **Impact:** Running two `ticket-service` replicas causes duplicate Kafka publishes for the same outbox row. Worse, holding `@Transactional` across up to 50 synchronous `get(5, TimeUnit.SECONDS)` calls ties up a HikariCP connection for up to 250 seconds during broker degradation, and any DB commit failure rolls back status updates for events already sent to Kafka.
- **Fix:** Claim a batch using a native query with `FOR UPDATE SKIP LOCKED` (or ShedLock), release the read transaction, publish each event individually, and update its `SENT`/`FAILED` status in a short per-event transaction.

#### [S2] Partial Orchestration Result Throws `IllegalStateException` in State Machine

- **Location:** `ticket-service/src/main/java/com/aisupport/ticket/service/TicketService.java:511-522` and `ticket-service/src/main/java/com/aisupport/ticket/entity/Ticket.java:111-119`
- **Evidence:**

```java
if (event.analysis() != null) {
    applyAnalysis(ticket, event.analysis());
    ticket.transitionTo(TicketStatus.ANALYZED);
}
if (event.routing() != null) {
    applyRouting(ticket, event.routing());
    ticket.transitionTo(TicketStatus.ASSIGNED);
}
```

- **Impact:** `Ticket.VALID_TRANSITIONS` permits `ANALYZING -> ANALYZED` and `ANALYZED -> ASSIGNED`, but not `ANALYZING -> ASSIGNED`. If `TicketOrchestratedEvent` arrives with `analysis() == null` and `routing() != null`, `transitionTo(ASSIGNED)` throws `IllegalStateException` and triggers consumer retries.
- **Fix:** Either allow `ANALYZING -> ASSIGNED` in `VALID_TRANSITIONS` for fallback orchestration outcomes or transition to `ANALYZED` before applying routing when analysis is absent.

#### [S2] Missing Kafka Consumer Error Handler / Dead-Letter Topic

- **Location:** `ticket-service/src/main/java/com/aisupport/ticket/consumer/TicketOrchestratedConsumer.java:29-48` and `ticket-service/src/main/resources/application-local.properties:58-60`
- **Evidence:**

```java
} catch (Exception ex) {
    log.error("Failed to process ticket-orchestrated event key={}", consumerRecord.key(), ex);
    throw new TicketEventProcessingException("Error processing ticket-orchestrated event", ex);
}
```

- **Impact:** `ErrorHandlingDeserializer` protects against malformed JSON poison pills, but business exceptions (such as `TicketNotFoundException` or transient DB errors) rely on Spring Kafka's default `DefaultErrorHandler` with no backoff and no Dead Letter Topic (`*.DLT`), silently dropping records after 9 immediate retries.
- **Fix:** Configure a `DefaultErrorHandler` bean with `DeadLetterPublishingRecoverer` and exponential backoff (`ExponentialBackOffWithMaxRetries`), shared across Kafka-consuming services.

#### [S2] Unbounded List Endpoints Without Pagination

- **Location:** `ticket-service/src/main/java/com/aisupport/ticket/controller/CustomerTicketController.java:74-79` and `ticket-service/src/main/java/com/aisupport/ticket/controller/TicketManagementController.java:75-90`
- **Evidence:**

```java
@GetMapping
public ResponseEntity<List<TicketResponse>> getAllTickets(
    @RequestParam(required = false) String status) {
```

- **Impact:** Both `/api/v1/tickets/my` and `/api/v1/tickets` load all matching tickets into memory without `Pageable` or `@Max(100)` enforcement, contradicting `.agents/AGENTS.md` and risking OOM/latency spikes as ticket volume grows.
- **Fix:** Accept `Pageable` (capped at size 100) and return `Page<TicketResponse>`.

---

### `ai-orchestration-service`

#### [S2] Hexagonal Architecture Claim Violated by Direct `application -> infrastructure` Imports

- **Location:** `ai-orchestration-service/src/main/java/com/aisupport/orchestration/application/workflow/WorkflowEngineImpl.java:17-20` (and 50+ files in `application/`)
- **Evidence:**

```java
import com.aisupport.orchestration.infrastructure.persistence.entity.WorkflowCheckpointEntity;
import com.aisupport.orchestration.infrastructure.persistence.entity.WorkflowExecutionEntity;
import com.aisupport.orchestration.infrastructure.persistence.repository.WorkflowCheckpointRepository;
import com.aisupport.orchestration.infrastructure.persistence.repository.WorkflowExecutionRepository;
```

- **Impact:** `README.md:509` states that `ai-orchestration-service` uses a strict Hexagonal Architecture, yet `application` classes depend directly on JPA entities, Spring Data repositories, and web/client infrastructure classes.
- **Fix:** Define domain/application port interfaces (e.g., `WorkflowExecutionStore`, `CheckpointStore`) in `domain/` or `application/port/` and move JPA entity mapping into `infrastructure/persistence/`.

#### [S2] Dead `TimeLimiter` Config, Unbounded `RestClient` Timeouts, and Broken `CircuitBreaker`/`Retry` Composition

- **Location:** `ai-orchestration-service/src/main/java/com/aisupport/orchestration/infrastructure/client/ResilientAnalysisClient.java:26-28`, `ai-orchestration-service/src/main/java/com/aisupport/orchestration/config/RestClientConfig.java:25-30`, and `ai-orchestration-service/src/main/resources/application-local.properties:54-71`
- **Evidence:**

```java
@Override
@CircuitBreaker(name = "analysis", fallbackMethod = "analyzeFallback")
@Retry(name = "analysis", fallbackMethod = "analyzeFallback")
public Result<AnalysisResult> analyze(Long ticketId, String content) {
```

- **Impact:** `resilience4j.timelimiter.instances.*.timeout-duration=3s` has no effect because the client methods are synchronous and not annotated with `@TimeLimiter`, and `RestClientConfig` sets neither connect nor read timeouts. Additionally, attaching `fallbackMethod` to both `@CircuitBreaker` and `@Retry` causes the inner aspect to catch exceptions and return `Result.failure(...)`, so the outer aspect never sees an exception—disabling either retries or circuit-breaker failure counting.
- **Fix:** Configure explicit `JdkClientHttpRequestFactory` connect/read timeouts on `RestClient.Builder` in `RestClientConfig`, remove `fallbackMethod` from the inner `@Retry` annotation so exceptions propagate to `@CircuitBreaker`, and remove unused `timelimiter` properties (or convert to `CompletableFuture`).

#### [S2] Idempotency Keyed on `correlationId` with Hardcoded Version `1`

- **Location:** `ai-orchestration-service/src/main/java/com/aisupport/orchestration/infrastructure/messaging/consumer/OrchestrationEventConsumer.java:58-61` and `ai-orchestration-service/src/main/java/com/aisupport/orchestration/application/workflow/WorkflowEngineImpl.java:79-89`
- **Evidence:**

```java
if (executionRepository.existsByCorrelationIdAndDefinitionIdAndVersion(
        context.getCorrelationId(), workflowId, 1)) { // Assume v1
```

- **Impact:** Keying idempotency on `correlationId` (and hardcoding version `1`) fails if a `TicketCreatedEvent` arrives without a correlation header (where `initializeContext` generates a random UUID) or if workflow definitions advance beyond v1.
- **Fix:** Key workflow deduplication on `(ticketId, definitionId, definition.getVersion())` or an immutable `eventId` stored on `TicketCreatedEvent`.

---

### `ai-analysis-service`

#### [S2] No LLM Timeout, Raw Prompt Interpolation, and Trace Logging of Ticket Messages

- **Location:** `ai-analysis-service/src/main/java/com/aisupport/analysis/llm/AbstractChatProvider.java:58-72,92` and `ai-analysis-service/src/main/resources/application-local.properties:159`
- **Evidence:**

```java
promptVariables.put("subject", subject == null ? "" : subject);
promptVariables.put("message", message == null ? "" : message);
...
log.trace("Original ticket message that caused failure: {}", message);
```

- **Impact:** Unsanitized user text is interpolated directly into the prompt template (prompt-injection risk), customer PII in ticket text is forwarded to Google GenAI/OpenAI without redaction, and `AbstractChatProvider` has no call timeout. Additionally, `application-local.properties:159` sets `spring.ai.openai.api-key=${OPENAI_API_KEY:xxx}` as a non-empty fallback value.
- **Fix:** Delimit untrusted user input in the prompt template with explicit system instructions, add a PII-scrubbing step before external LLM calls, remove the `:xxx` fallback on `OPENAI_API_KEY`, and configure client-level HTTP timeouts on the Spring AI model client.

---

### `routing-service`

#### [S3] Unused Resilience4j Dependency and Hardcoded Fallback Queue/SLA

- **Location:** `routing-service/pom.xml:95` and `routing-service/src/main/java/com/aisupport/routing/service/RoutingService.java:58-66,95-102`
- **Evidence:**

```java
String team = rule != null ? rule.getAssignToTeam() : "general-support";
TicketPriority priority = rule != null && rule.getPriorityOverride() != null
        ? rule.getPriorityOverride() : TicketPriority.MEDIUM;
Integer sla = rule != null && rule.getSlaHours() != null ? rule.getSlaHours() : 24;
```

- **Impact:** `routing-service/pom.xml` pulls in `spring-cloud-starter-circuitbreaker-resilience4j` without any Resilience4j usage or config, and the default fallback (`general-support`, `MEDIUM`, `24h`) is duplicated inline in `route()` and `routeSync()`.
- **Fix:** Remove the unused Resilience4j starter from `routing-service/pom.xml` and externalize the default fallback values into a `@ConfigurationProperties` class.

---

### `rag-service`

#### [S1] Stale Vector Chunks Retained When Article Content Is Updated

- **Location:** `rag-service/src/main/java/com/aisupport/rag/service/KnowledgeArticleService.java:99-112`
- **Evidence:**

```java
boolean contentChanged = applyUpdates(existing, dto);
if (contentChanged) {
    existing.setEmbeddingStatus(EmbeddingStatus.PENDING);
}
KnowledgeArticle saved = repository.save(existing);
syncIfReady(saved);
```

- **Impact:** When an article's title or content changes, `embeddingStatus` is reset to `PENDING`, but `embeddingService.deleteVectorChunks(id)` is never called. When `embedPendingArticles()` runs next, `vectorStore.add(chunkedDocs)` appends new chunks alongside the stale chunks in `vector_store`, causing RAG retrieval to surface outdated content.
- **Fix:** Call `embeddingService.deleteVectorChunks(id)` whenever `contentChanged` is `true` before re-queueing the article as `PENDING`.

#### [S2] `@Transactional` Rollback Swallows `EmbeddingStatus.FAILED` and Holds DB Connection During Embedding API Calls

- **Location:** `rag-service/src/main/java/com/aisupport/rag/service/KnowledgeEmbeddingService.java:42-105`
- **Evidence:**

```java
@Transactional
public int embedPendingArticles() {
...
    try {
        vectorStore.add(chunkedDocs);
        repo.updateEmbeddingStatus(embeddedIds, EmbeddingStatus.READY);
    } catch (Exception ex) {
        repo.updateEmbeddingStatus(embeddedIds, EmbeddingStatus.FAILED);
        throw ex;
    }
```

- **Impact:** Rethrowing `ex` inside `@Transactional` rolls back both `PROCESSING` and `FAILED` status updates, leaving failed articles stuck in `PENDING` for infinite retries while holding a PostgreSQL connection open during external Google GenAI embedding HTTP calls.
- **Fix:** Remove `@Transactional` from `embedPendingArticles()` and persist `PROCESSING`, `READY`, and `FAILED` state transitions in small, separate transactions (`REQUIRES_NEW` or repository methods outside an outer TX).

#### [S2] Unauthenticated `/api/internal/rag/articles/**` Endpoints Combined with `permitAll()`

- **Location:** `rag-service/src/main/java/com/aisupport/rag/config/SecurityConfig.java:33-35,90` and `rag-service/src/main/java/com/aisupport/rag/controller/KnowledgeArticleController.java:26-91`
- **Evidence:**

```java
private static final List<String> SERVICE_SPECIFIC_PUBLIC_ENDPOINTS = List.of(
        "/api/internal/**"
);
```

- **Impact:** `KnowledgeArticleController` exposes full CRUD (`POST`, `PUT`, `DELETE`, `bulk-publish`, `sync-embeddings`) under `/api/internal/rag/articles` with zero authorization checks, reachable directly if network isolation is misconfigured—and reachable externally today via the gateway's `/rag-docs/**` rewrite bypass.
- **Fix:** Require internal service authentication or `ADMIN` role on `/api/internal/rag/articles/**` (or separate internal read-only search from admin article management under `/api/v1/rag/articles/**` with `@PreAuthorize("hasRole('ADMIN')")`).

---

### `common-library`

#### [S3] Domain-Specific Ticket Validation Coupled into `common-library`

- **Location:** `common-library/src/main/java/com/aisupport/common/util/TicketPreValidator.java` and `common-library/src/main/java/com/aisupport/common/util/SupportRequestDictionary.java`
- **Evidence:** `TicketPreValidator` is used only by `ticket-service` (`CustomerTicketController.java:53`) and `ai-analysis-service` (`WritingAssistantService`), yet lives in `common-library` (`0.0.1-SNAPSHOT`), forcing multi-service rebuilds whenever ticket validation heuristics change.
- **Fix:** Move `TicketPreValidator` and `SupportRequestDictionary` into `ticket-service` (or version `common-library` explicitly and limit it to stable contracts: DTOs, events, enums, `ErrorResponse`, and security constants).

---

### `ai-support-dashboard`

#### [S3] Refresh Token Stored in `localStorage`

- **Location:** `ai-support-dashboard/src/lib/token-manager.ts:10-28`
- **Evidence:**

```ts
let memoryAccessToken: string | null = null;
const REFRESH_TOKEN_KEY = "ai_support_refresh_token";
...
setRefreshToken(token: string) {
  localStorage.setItem(REFRESH_TOKEN_KEY, token);
}
```

- **Impact:** While storing the access token in memory protects it from XSS exfiltration, storing the 7-day refresh token in `localStorage` allows any XSS payload to read it and mint new access tokens.
- **Fix:** Document this as an accepted V1 trade-off or migrate refresh-token transport to an `HttpOnly`, `Secure`, `SameSite=Strict` cookie managed by `auth-service` (noting ADR-004's current stateless `CookieGuardFilter` constraint).

---

### `infra`

#### [S2] `postgres` Lacks Healthcheck, Persistent Volume, Pinned Tag, and Localhost Port Binding

- **Location:** `infra/docker-compose.yml:6-11,37-47,58-59`
- **Evidence:**

```yaml
postgres:
  image: ankane/pgvector:latest
  container_name: postgres
  command: ["postgres", "-p", "5433"]
  volumes:
    - ./init.sql:/docker-entrypoint-initdb.d/init.sql
  ports:
    - "5433:5433"
```

- **Impact:** `ankane/pgvector:latest` is unpinned (and deprecated in favor of `pgvector/pgvector`), `postgres` has no `healthcheck` or persistent data volume (destroying all data on container recreation), no container defines memory/CPU limits, and ports `5433`, `9092`, `29092`, and `9090` bind to `0.0.0.0`.
- **Fix:** Switch to a pinned `pgvector/pgvector:pg16` (or matching PG version) image, add a `pg_isready` healthcheck and a named `pgdata:/var/lib/postgresql/data` volume, bind host ports to `127.0.0.1:...`, and add `mem_limit` / `deploy.resources.limits`.

---

## 5. Cross-Cutting Findings

### Git History Secret Exposure (S1)

- **Location:** Git commits `2e2300b`, `6f1ebbe`, `37c01cf`, `5e53f26`
- **Evidence:** `git show 2e2300b` reveals `+gemini.api-key=AIzaSy...Ct5A` (redacted). `.env` itself is properly gitignored and has never been committed (`git log --all -- .env` is empty), and `.env.example` contains only placeholder values.
- **Impact:** Anyone with read access to the repository history can extract the historical Gemini API key.
- **Fix:** Revoke and rotate the exposed key in Google Cloud / AI Studio immediately, and rewrite git history (`git filter-repo`) if the repository remains public.

### Missing Outgoing `RestClient` Correlation ID Propagation (S3)

- **Location:** `ai-orchestration-service/src/main/java/com/aisupport/orchestration/config/RestClientConfig.java:25-30` and `DefaultAnalysisClient.java:25-28`
- **Impact:** Kafka consumers restore `X-Correlation-Id` into `MDC`, but `RestClient.Builder` has no `ClientHttpRequestInterceptor` reading `MDC.get(Correlation.MDC_KEY)` and attaching `X-Correlation-Id` to synchronous REST tool calls (`ai-analysis-service`, `routing-service`, `rag-service`, `ticket-service`). Downstream services therefore generate a new random UUID, breaking end-to-end trace continuity.
- **Fix:** Register a `ClientHttpRequestInterceptor` on `loadBalancedRestClientBuilder` in `RestClientConfig` to propagate `X-Correlation-Id` from `MDC`.

### Schema Management & Timestamp Consistency (S2)

- **Location:** `*/src/main/resources/application-local.properties` (`spring.jpa.hibernate.ddl-auto=update`)
- **Impact:** All JPA services rely on Hibernate `ddl-auto=update` with no Flyway or Liquibase migrations, making column renames, constraint changes, and rollbacks unsafe in production. (On the positive side, entities consistently use `java.time.Instant` and `hibernate.jdbc.time_zone=UTC`.)
- **Fix:** Introduce Flyway migrations per service database and switch `ddl-auto` to `validate`.

### Spring Boot 4.0.0-M2 Milestone Pin (S3)

- **Location:** `aisupport-parent/pom.xml:107-111`
- **Evidence:**

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-aop</artifactId>
    <version>4.0.0-M2</version>
</dependency>
```

- **Impact:** Pins `spring-boot-starter-aop` to milestone `4.0.0-M2` despite `spring-boot-starter-parent` being `4.2.0` (note: in Spring Boot 4, starter coordinates/packaging changed for AOP; **UNVERIFIED** whether `4.2.0` retains this artifactId or moved it to `spring-boot-starter-aspectj`).
- **Fix:** Verify the Spring Boot 4.2.0 AOP/AspectJ starter coordinate and remove the `4.0.0-M2` milestone pin.

### Redundancy Inventory (S3)

| Artifact / Pattern               | Copies | Locations                                                                                               | Observed Drift                                                                                     |
| -------------------------------- | -----: | ------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------- |
| `CorrelationIdFilter` + `FilterConfig` |  6 | `auth`, `ticket`, `ai-analysis`, `routing`, `rag`, `ai-orchestration`                                   | Identical 43-line servlet filter duplicated across all 6 WebMVC services instead of `common-library` |
| `OutboxEvent*` (4 classes each)  |      5 | `ticket`, `ai-analysis`, `routing`, `rag`, `ai-orchestration`                                           | Nearly identical poller/entity/service/repo copied 5 times                                         |
| `GlobalExceptionHandler`         |      5 | `auth`, `ticket`, `ai-analysis`, `routing`, `rag`                                                       | `auth` sets `path` via `request.getRequestURI()`, while `ticket`/`rag` use `request.getDescription(false)` (`uri=...`); `rag` omits `MethodArgumentNotValidException` and `AccessDeniedException` |
| `SecurityConfig`                 |      6 | `auth`, `ticket`, `ai-analysis`, `routing`, `rag`, `ai-orchestration`                                   | Identical boilerplate except `PUBLIC_ENDPOINTS` (`rag` and `auth` permit `/api/internal/**`)       |
| `application-local.properties`   |      6 | `auth`, `ticket`, `ai-analysis`, `routing`, `rag`, `ai-orchestration`                                   | `routing-service` line 100 logs `com.aisupport.ticket=DEBUG`; `ticket-service` omits `logging.pattern.*` |

### TODO / FIXME Census

Only two markers exist across the entire repository:

1. `ai-support-dashboard/src/features/workspace/components/TicketDetailView.tsx:301` — `onClick={() => {/* TODO: Implement assign modal */ }}` (unwired UI action).
2. `ai-orchestration-service/src/main/java/com/aisupport/orchestration/application/agent/AgentDashboardService.java:169` — false-positive match on `toDouble` (`mapToDouble`), not a TODO.

---

## 6. Tests & CI Assessment

### Per-Module Test Results (Observed)

| Module                     | Tests Run | Failures | Errors | Skipped | Notes                                                         |
| -------------------------- | --------: | -------: | -----: | ------: | ------------------------------------------------------------- |
| `common-library`           |        11 |        0 |      0 |       0 | Unit tests for `CookieGuardFilter` and `TicketPreValidator`   |
| `discovery-service`        |         1 |        0 |      0 |       0 | `@SpringBootTest` context load                                |
| `api-gateway`              |         7 |        0 |      0 |       0 | `JwtAuthenticationFilterTest` and `GatewayRoutingConfig`      |
| `auth-service`             |        13 |        0 |      0 |       1 | `AuthServiceApplicationTests` skipped                         |
| `ticket-service`           |         8 |        0 |      0 |       1 | `TicketServiceApplicationTests` skipped                       |
| `ai-analysis-service`      |        12 |        0 |      0 |       1 | `AiAnalysisServiceApplicationTests` skipped                   |
| `routing-service`          |         5 |        0 |      0 |       1 | `RoutingServiceApplicationTests` skipped                      |
| `rag-service`              |        16 |        0 |      0 |       1 | `RagServiceApplicationTests` skipped                          |
| `ai-orchestration-service` |         8 |        0 |      0 |       0 | MCP configuration/provider tests only; 0 workflow engine tests |
| **Total**                  |    **81** |    **0** |  **0** |   **5** |                                                               |

### Test & CI Gaps

- **No Testcontainers or Kafka/PostgreSQL integration tests run in CI:** Although `testcontainers-bom` (`2.0.5`) is declared in `aisupport-parent/pom.xml:73,218`, the 5 `*ApplicationTests` classes are skipped and `ai-orchestration-service` has **zero** unit or integration tests covering `WorkflowEngineImpl`, `OrchestrationEventConsumer`, or `ResilientAnalysisClient`.
- **CI skips `common-library` tests and omits `ai-orchestration-service` Docker image (S4):** `.github/workflows/ci-cd.yml:54` runs `common-library` with `-DskipTests`, and lines `112-131` build/push Docker images for 7 services while omitting `ai-orchestration-service`. The workflow also lacks a `concurrency` group, container vulnerability scanning (Trivy/Grype), and `npm audit`.
- **Documentation / Badge Drift (S4):** `README.md:9` displays a badge for `.github/workflows/deploy-aws.yml`, which does not exist in `.github/workflows/`. `.env.example:21` lists `CORS_ALLOWED_ORIGINS=http://localhost:3000`, whereas Vite runs on `5173` (`README.md:316`) and `CorsConfig` hardcodes `*`.

---

## 7. What Is Done Well

- **Atomic Outbox Write & MDC Preservation:** `ticket-service/src/main/java/com/aisupport/ticket/outbox/OutboxEventService.java:22-40` captures `MDC.get(Correlation.MDC_KEY)` and persists `OutboxEvent` inside the ticket creation transaction, and `OutboxEventPublisher.java:71-87,112` restores MDC and cleans it up in `finally`.
- **Optimistic Locking & Explicit Ticket State Machine:** `ticket-service/src/main/java/com/aisupport/ticket/entity/Ticket.java:46-47,111-140` enforces `@Version` concurrency control and explicit `VALID_TRANSITIONS` rather than arbitrary status mutation.
- **Kafka Poison-Pill Deserialization Guard:** All Kafka-consuming services wrap `JsonDeserializer` in `ErrorHandlingDeserializer` with `spring.json.trusted.packages=com.aisupport.*` and `enable-auto-commit=false` (`ticket-service/src/main/resources/application-local.properties:40-51`).
- **Password & Refresh Token Hygiene:** `auth-service/src/main/java/com/aisupport/auth/config/PasswordConfig.java:13` uses `BCryptPasswordEncoder(12)`, `JwtService.java:94-118` hashes refresh tokens with SHA-256 before persistence, and `AuthService.java:84` locks the row with `findByTokenForUpdate`.
- **Stateless API Enforcement (`CookieGuardFilter`):** `common-library/src/main/java/com/aisupport/common/security/CookieGuardFilter.java` enforces ADR-004 at runtime across services to prevent accidental cookie-based auth without CSRF protection.
- **Proactive + Reactive Token Refresh in Frontend:** `ai-support-dashboard/src/lib/api-client.ts:62-120` handles both `X-Access-Token-Refresh: true` proactive refresh and queued `401` retry without race conditions.

---

## 8. Appendix

### Environment & Commands Executed

- **OS:** Windows (`f:\Workspace\ai-support-system`)
- **Java / Maven:** Java 21, Maven Wrapper (`aisupport-parent/mvnw.cmd`, `apache-maven-3.9.12` cached)
- **Compile:** `.\aisupport-parent\mvnw.cmd -B -ntp -f aisupport-parent\pom.xml -q -DskipTests compile` — `SUCCESS` (exit `0`)
- **Test:** `.\aisupport-parent\mvnw.cmd -B -ntp -f aisupport-parent\pom.xml test` — `SUCCESS` (exit `0`, `56.663s`, 81 tests run, 0 failures, 0 errors, 5 skipped)
- **Compose validation:** `docker-compose -f infra/docker-compose.yml config --quiet` — `SUCCESS` (exit `0`)
