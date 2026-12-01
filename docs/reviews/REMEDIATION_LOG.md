# Audit Remediation Log

**Branch:** `audit-remediation` (created from `dev` at `ffdd54c`, the audited HEAD; `main` at `d119c6e` predated the Spring Boot 4.2.0 / Spring AI 2.1.0 dependency upgrades)  
**Date:** 2026-12-02  
**Full Audit Report:** [CODE_REVIEW.md](CODE_REVIEW.md)

## 1. Remediation Summary

| ID  | Finding                                                  | Severity | Commit    | Test Added / Updated                                                         | Status                                                                 |
| --- | -------------------------------------------------------- | -------- | --------- | ---------------------------------------------------------------------------- | ---------------------------------------------------------------------- |
| A1  | Gateway `*-docs/**` unauthenticated bypass               | S1       | `cbd3377` | `JwtAuthenticationFilterTest` (rejects `/ticket-docs/api/v1/tickets`, allows `/*/v3/api-docs` with headers stripped) | FIXED                                                                  |
| A2  | `rag-service` unauthenticated `/api/internal/**` CRUD    | S2       | `d79c197` | `JwtAuthenticationFilterTest` (`shouldDenyExternalAccessToInternalServiceEndpoints`) | FIXED (internal path kept `permitAll()` for `DefaultKnowledgeArticleClient`; external `/api/internal/**` and `/*/api/internal/**` blocked at gateway with `403`) |
| A3  | Historical Gemini API key in git history (`2e2300b` etc.) | S1      | `989235c` | Gitleaks CI job + `.gitleaks.toml` allowlist                                 | FIXED (CI scanning added; key rotation + optional history purge require manual action) |
| B1  | Gateway wildcard CORS with `allowCredentials(true)`      | S2       | `36a1f92` | `CorsConfigTest` (`shouldAllowConfiguredOriginAndRejectWildcardOrigin`)      | FIXED                                                                  |
| B2  | JWT missing issuer, audience, clock skew, 7x parsing     | S2       | `bf3a9cd` | `JwtUtilTest` (3 cases) + `JwtAuthenticationFilterTest`                      | FIXED                                                                  |
| B3  | Missing HTTP client timeouts in orchestrator & analysis  | S2       | `70873ca` | `RestClientConfigTest`                                                       | FIXED                                                                  |
| B4  | Broken Resilience4j `@CircuitBreaker`/`@Retry` + dead `timelimiter` | S2 | `f6f254a` | Verified by D1 (`ResilientAnalysisClientWireMockTest`)                      | FIXED                                                                  |
| B5  | Stale vector chunks retained on article content update   | S1       | `2324820` | `KnowledgeArticleServiceTest` (2 cases)                                      | FIXED                                                                  |
| B6  | `@Transactional` rollback swallows `EmbeddingStatus.FAILED` | S2    | `14ee522` | `KnowledgeEmbeddingServiceTest` (`TransactionTemplate` failure-commit test)  | FIXED                                                                  |
| B7  | Missing Kafka consumer DLQ and backoff                   | S2       | `02b01c0` | `KafkaErrorHandlerConfigTest` (`ticket-service` + `ai-orchestration-service`) | FIXED (remaining 3 consumer services deferred for shared starter consolidation) |
| B8  | Outbox poller multi-instance race + long `@Transactional` | S2      | `204a258` | `OutboxEventPublisherTest` (5-service outbox family updated)                 | FIXED                                                                  |
| B9  | Refresh token hard-delete prevents reuse detection       | S2       | `97e61bc` | `AuthServiceTest` (replay revokes all user tokens; valid rotation marks revoked) | FIXED                                                                  |
| B10 | `Ticket` state machine rejects `ANALYZING -> ASSIGNED`   | S2       | `3111f8e` | `TicketStateTransitionTest` (2 cases)                                        | FIXED                                                                  |
| B11 | Gateway returns empty 401/403 body                       | S2       | `8c7519a` | `JwtAuthenticationFilterTest` (asserts JSON `ErrorResponse` body)            | FIXED                                                                  |
| B12 | `RestClient` does not propagate `X-Correlation-Id`       | S3       | `e9eee87` | `RestClientConfigTest` (`MockRestServiceServer` header assertion)            | FIXED                                                                  |
| B13 | Password max length, 409 conflict mapping, dummy API key | S2       | `6805001` | `GlobalExceptionHandlerTest` (`409 Conflict` on `DataIntegrityViolationException`) | FIXED                                                                  |
| C1  | Dead `deploy-aws.yml` badge & strict hexagonal claim     | S4       | `86003d7` | —                                                                            | FIXED                                                                  |
| C2  | `.env.example` `CORS_ALLOWED_ORIGINS` port 3000 vs 5173  | S4       | `369ee77` | —                                                                            | FIXED                                                                  |
| C3  | `routing-service` unused Resilience4j dep + hardcoded fallbacks | S3 | `cef666f` | `RoutingServiceTest` (updated for `RoutingFallbackProperties`)              | FIXED                                                                  |
| C4  | Gateway `CorrelationIdFilter` overwrites inbound ID      | S3       | `fd257df` | `CorrelationIdFilterTest` (2 cases)                                          | FIXED                                                                  |
| C5  | `spring-boot-starter-aop` `4.0.0-M2` milestone pin       | S3       | —         | Compile check (`mvn -q -DskipTests compile`) failed without explicit version | BLOCKED — Spring Boot `4.2.0` parent BOM no longer manages `spring-boot-starter-aop`; `4.0.0-M2` pin restored |
| C6  | `infra/docker-compose.yml` unpinned `latest` & missing healthcheck/volume | S2 | `8b9b271` | `docker-compose -f infra/docker-compose.yml config --quiet` (exit `0`)       | FIXED                                                                  |
| C7  | CI missing `concurrency` group and image scan            | S4       | `81b64c8` | —                                                                            | FIXED                                                                  |
| C8  | Cross-link `CODE_REVIEW.md` from `IMPROVEMENT_LOG.md`    | S4       | `0891c5a` | —                                                                            | FIXED                                                                  |
| D1  | WireMock fault-injection test + Resilience4j aspect order | S2      | `098402a` | `ResilientAnalysisClientWireMockTest` (2 cases; caught & fixed aspect order) | FIXED                                                                  |
| D2  | ArchUnit frozen hexagonal boundary rule                  | S2       | `0fa2475` | `HexagonalArchitectureTest` + `src/test/frozen/` baseline                    | FIXED                                                                  |
| E1  | Orchestrator idempotency keyed on `correlationId` + v1   | S2       | `67ca1c6` | `OrchestrationEventConsumerTest`, `WorkflowEngineImplIdempotencyTest`        | FIXED (re-keyed on `(ticketId, definitionId, version)`)                |
| E2  | `ci-cd.yml` skipped `common-library` tests & omitted `ai-orchestration-service` Docker | S4 | `3cbd7f2` | —                                                                            | FIXED                                                                  |
| E3  | Missing rate limiting on `/api/v1/auth/login` & `/register` | S3    | `743f34f` | `AuthRateLimitFilterTest`                                                    | FIXED (gateway `AuthRateLimitFilter` per-IP fixed-window limiter)      |

## 2. Deferred Items

- Flyway/Liquibase migrations per service (replacing `spring.jpa.hibernate.ddl-auto=update`).
- Pagination on `ticket-service` list endpoints (`/api/v1/tickets/my`, `/api/v1/tickets`).
- Consolidating duplicated `CorrelationIdFilter`, `OutboxEvent*`, `GlobalExceptionHandler`, and `KafkaErrorHandlerConfig` into a shared starter.
- Cleaning up the frozen ArchUnit hexagonal violations baseline in `ai-orchestration-service`.

## 3. Manual Actions for the Maintainer

1. **Rotate the exposed Google Gemini API key** in Google AI Studio / Google Cloud Console (committed historically in `2e2300b`, `6f1ebbe`, `37c01cf`, `5e53f26`; absent from `HEAD` and `.env` is gitignored).
2. **Optional git history purge:** If the repository remains public, run `git filter-repo` to strip the historical key and coordinate a force-push, and enable **GitHub Secret Scanning + Push Protection** in repository security settings.
3. **Verify `infra/docker-compose.yml` locally:** Run `docker compose --env-file .env -f infra/docker-compose.yml up -d` and confirm `postgres` (`pgvector/pgvector:pg16`) passes its `pg_isready` healthcheck and initializes all 6 databases via `infra/init.sql`.
4. **Review and merge `audit-remediation`** into `dev` / `main`.
