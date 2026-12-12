# Design & Interview Notes

## 1. Why MongoDB?

The assignment is a read-heavy restaurant discovery use case with location-aware search and a long-term cloud-native goal. MongoDB fits the document-shaped access pattern and provides native geospatial indexing/querying.

## 2. Why multiple collections instead of one?

The main restaurant aggregate is optimized for the customer read path, but not every piece of data has the same lifecycle.

- `restaurants`: operational discovery aggregate
- `countries`: stable reference/master data
- `cuisines`: canonical taxonomy/reference data
- `import_runs`: ingestion metadata
- future `restaurant_menus` / `restaurant_reviews`: high-cardinality data with separate lifecycles

This demonstrates a deliberate mix of embedding, referencing and denormalization.

## 3. Why embed rating/pricing/operations?

They are bounded value objects that are normally read with the restaurant. Embedding avoids a join/lookup for the main API path.

## 4. Why duplicate country/cuisine names?

The reference collections provide canonical data, while the restaurant document keeps a read-optimized snapshot. This is intentional denormalization for the hot path.

## 5. Why GeoJSON + 2dsphere?

The API must calculate distance from request latitude/longitude. GeoJSON Point + `2dsphere` allows MongoDB to perform the geospatial operation. Coordinates are stored `[longitude, latitude]`.

## 6. Why `$geoNear`?

Distance calculation and proximity ordering are performed by MongoDB instead of retrieving the full collection and calculating distance in Java. The same aggregation path applies filters, `maxDistance`, and pagination in a single database round trip via `$facet`.

## 7. Natural-language parsing strategy (Gemini + deterministic fallback)

`NaturalLanguageSearchService` supports two modes behind one contract:

- **Optional Gemini Interactions API (`gemini-4-hydrogen`)**: When `GEMINI_API_KEY` is configured, queries are parsed into structured JSON filters via `v1/interactions` (`store: false`, JSON Schema `response_format`) with an in-memory LRU cache and a 4s HTTP timeout.
- **Deterministic fallback parser**: When `GEMINI_API_KEY` is unset (the default zero-dependency mode) or if the Gemini call fails, a deterministic regex/token parser extracts city, cuisine/keyword, max cost, currency (`Rs.`/`INR` → `Indian Rupees(Rs.)`), minimum rating, and sort/order.

Both modes output the same structured criteria and reuse the identical MongoDB query/index path.

## 8. Migration strategy

1. Profile existing relational access patterns.
2. Define and validate the MongoDB schema/indexes.
3. Backfill the restaurant discovery data.
4. Establish CDC or controlled synchronization.
5. Validate IDs, counts and business-level correctness.
6. Shadow/compare MongoDB results.
7. Route a small percentage of reads to MongoDB.
8. Increase traffic gradually.
9. Move ownership to MongoDB when confidence is established.
10. Retire the legacy discovery read path after a rollback window.

## 9. Reliability and performance

- stateless Spring Boot API for horizontal scaling
- concurrency-safe collection/index initialization and atomic distributed lease in `import_runs` (`ownerId`, heartbeat renewal, expired-lease recovery, bounded startup wait)
- standalone-safe restaurant creation with `BulkOperations` cuisine updates, observable non-fatal failure metrics, and aggregation-based `reconcileCuisineCatalog()` recovery (multi-document ACID transactions via replica set deferred to Future Scope)
- bounded pagination (`limit <= 100`, `page <= 1000`) and `2s` MongoDB `maxTime` bounds
- targeted compound & `2dsphere` indexes with regex-escaped `^prefix` bounds (zero `COLLSCAN`)
- query validation/allowlists (including currency-scoped cost queries) and server-side `DEFAULT_TENANT_ID` enforcement
- connection-pool tuning (`maxPoolSize=50`, `connectTimeoutMS=2000`, `socketTimeoutMS=5000`)

## 10. Future scale

Do not introduce sharding, Kafka, Redis, replica-set multi-document transactions, live FX pipelines, or Kubernetes merely to make a 9,551-row take-home look complex. If workload grows materially or requirements expand:

- **Cross-currency comparison**: introduce a normalized reference currency field with a documented FX rate source and timestamp, and later live FX synchronization.
- **Strict multi-collection atomicity**: migrate standalone MongoDB to a replica set for multi-document ACID transactions (or Change Streams / outbox for derived `cuisines` counts).
- **Duplicate restaurant detection**: define branch/location business rules before enforcing uniqueness on `POST`.
- **Scale & Retrieval**: evaluate MongoDB Atlas Search, caching, sharding, and event-driven synchronization based on measured bottlenecks.

## 11. Failure modes

- MongoDB unavailable → `503 Service Unavailable` / query timeout → `504 Gateway Timeout`
- invalid or single-zero coordinates → `400 Bad Request`
- nearest search without coordinates → `400 Bad Request`
- unsupported sort or order → `400 Bad Request`
- invalid pagination or zero cost on `POST` → `400 Bad Request`
- missing/suspect source coordinates → restaurant remains discoverable in non-geo queries and is excluded from distance search
- zero cost in CSV → stored as `null` (`UNKNOWN_COST`) and excluded from `maxCostForTwo` / `sort=cost`

## 12. Data quality

The source CSV contains multiple anomalies handled during ingestion and querying: `0` cost (18 rows), `(0,0)` and single-zero coordinates (499 rows), out-of-country corrupt coordinates (`18419884` at `[34, 35]`), unrated `0.0` rows (2,148 rows), blank cuisines (9 rows), `"Phillipines"` typo, and `"Pounds(\u008c£)"` / Brazilian / Turkish mojibake.

## 13. Security, Auth & Regulatory Compliance (Future Phase)

To support BiteExpress's 2–3 year goal of transitioning to a cloud-native architecture and expanding internationally:

- **Authentication & Tenant-Bound Authorization**:
  - Client requests do **not** pass `tenantId`; the API currently resolves `DEFAULT_TENANT_ID = "biteexpress"` server-side.
  - Introduce OAuth 2.0 / OIDC (JWT) for consumer and partner clients, and API keys or mTLS for ISV B2B integrations, resolving `tenantId` strictly from signed JWT claims.
  - Apply RBAC separating public discovery reads (`GET`) from partner/admin writes (`POST`/`PUT`/`DELETE`).
- **API & Transport Security**:
  - Enforce TLS 1.3 in transit, strict CORS allowlists, request size limits, and per-tenant/per-IP rate limiting at the ingress/gateway.
  - Store secrets (`MONGODB_URI`, `GEMINI_API_KEY`, signing keys) in a managed secrets manager (e.g., AWS Secrets Manager, GCP Secret Manager, or HashiCorp Vault).
- **Database Security & PII Protection**:
  - Enable MongoDB Atlas encryption at rest, SCRAM-SHA-256 / X.509 authentication, VPC peering / PrivateLink, and least-privilege database roles.
  - Use MongoDB **Client-Side Field Level Encryption (CSFLE)** or **Queryable Encryption** for sensitive partner/user PII when order, review, and user-profile collections are introduced.
- **Global Data Residency & Regulatory Compliance (GDPR, India DPDP Act, PDPA)**:
  - Use MongoDB Atlas **Zone Sharding** to pin regional tenant/user records to compliant geographic clusters (e.g., `ap-south-1` for India DPDP, `eu-west-1` for EU GDPR).
  - Implement TTL indexes for ephemeral operational logs/events, automated data-subject deletion/anonymization workflows, and immutable audit logs for administrative writes.
