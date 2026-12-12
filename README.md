# BiteExpress Restaurant Discovery — MongoDB FDE Take-Home

A focused Java 21 / Spring Boot 3.5 + MongoDB 8.0 proof-of-concept (with a lightweight Vue 3 + Vite demo UI) for the BiteExpress restaurant-discovery assignment.

The assignment asks for four REST APIs, MongoDB as the operational datastore, filtering/sorting including request-coordinate distance, natural-language search, API-level automated tests, and a containerized solution that is easy to demo. The FDE focus is implementation depth, execution details, robust code design, containerization, and test coverage.

## 1. Architecture

```text
                         +----------------------+
                         | Vue 3 + Vite UI      |
                         | localhost:4200       |
                         +----------+-----------+
                                    |
                              /api proxy
                                    |
                         +----------v-----------+
                         | Spring Boot 3.5 API  |
                         | localhost:8080       |
                         +----------+-----------+
                                    |
                         +----------v-----------+
                         | MongoDB 8.0          |
                         | localhost:27017      |
                         +----------------------+

Collections:
  restaurants     -> primary restaurant discovery aggregate/read model
  countries       -> reference/master data
  cuisines        -> reference/taxonomy data
  import_runs     -> dataset ingestion metadata

Future collections, intentionally not populated by this MVP:
  restaurant_menus
  restaurant_reviews
  restaurant_events / CDC projection metadata
```

The restaurant document is intentionally denormalized for the read-heavy discovery path, while small, independently managed reference data is kept in separate collections.

## 2. MongoDB Data-Model Strategy

### `restaurants`

This is the operational aggregate used by the four APIs.

```json
{
  "_id": "16771090",
  "tenantId": "biteexpress",
  "schemaVersion": 1,
  "name": "Example Restaurant",
  "address": "Example Address",
  "city": "Gurgaon",
  "locality": "DLF Phase 1",
  "localityVerbose": "DLF Phase 1, Gurgaon",
  "country": "India",
  "countryCode": 1,
  "location": {
    "type": "Point",
    "coordinates": [77.0266, 28.4595]
  },
  "cuisines": [
    { "id": "north-indian", "name": "North Indian" },
    { "id": "chinese", "name": "Chinese" }
  ],
  "pricing": {
    "averageCostForTwo": 800,
    "currency": "Indian Rupees(Rs.)",
    "priceRange": 2
  },
  "operations": {
    "tableBooking": false,
    "onlineDelivery": true,
    "deliveringNow": true,
    "switchToOrderMenu": false
  },
  "rating": {
    "average": 4.2,
    "votes": 1250,
    "color": "Green",
    "text": "Very Good",
    "rated": true
  },
  "dataQualityFlags": []
}
```

Important MongoDB concepts demonstrated here:

- server-assigned `tenantId` (`DEFAULT_TENANT_ID = "biteexpress"` with a `TODO` for JWT/security-context resolution; no untrusted client `tenantId` parameters)
- versioned schemas (`schemaVersion: 1`) with collection-level `$jsonSchema` validation (`validationLevel: "strict"`)
- embedded documents (`pricing`, `operations`, `rating`)
- arrays of embedded subdocuments (`cuisines`) and normalized multikey search tokens (`searchTokens`, `cuisineSlugs`, `nameTokens`)
- references/denormalization (`countryCode`, cuisine IDs)
- GeoJSON `Point` with tenant-prefixed `2dsphere` compound index
- compound indexes aligned to tenant + read access patterns
- concurrency-safe collection/index initialization and atomic distributed-lease `import_runs` lock (`ownerId`, periodic lease renewal, expired-lease recovery, bounded startup wait)
- canonical currency normalization on `POST` and currency-scoped cost filtering/sorting (refuses cross-currency raw price comparisons when `currency` is omitted)
- bulk cuisine catalog updates (`BulkOperations`) with non-fatal observable fallback (`biteexpress.cuisine.catalog.update.failures` metric) and aggregation-based `reconcileCuisineCatalog()` recovery on standalone MongoDB
- single-pass aggregation with `$geoNear` + `$facet` and `2s` query `maxTime` bounds

## 3. Collections and Indexes

### `restaurants`

All indexes are prefixed with `tenantId` for multi-ISV isolation:

- `{ tenantId: 1, location: "2dsphere" }`
- `{ tenantId: 1, cityNormalized: 1, rating.average: -1 }`
- `{ tenantId: 1, cityNormalized: 1, cuisineSlugs: 1, rating.average: -1 }`
- `{ tenantId: 1, cuisineSlugs: 1, rating.average: -1 }`
- `{ tenantId: 1, cuisineTokens: 1, rating.average: -1 }`
- `{ tenantId: 1, searchTokens: 1, rating.average: -1 }`
- `{ tenantId: 1, nameTokens: 1 }`
- `{ tenantId: 1, nameNormalized: 1 }`
- `{ tenantId: 1, primaryCuisineNormalized: 1, rating.average: -1 }`
- `{ tenantId: 1, pricing.averageCostForTwo: 1 }`
- `{ tenantId: 1, pricing.currency: 1, pricing.averageCostForTwo: 1 }`
- `{ tenantId: 1, rating.average: -1 }`

You can verify `IXSCAN` / `GEO_NEAR_2DSPHERE` plans (and zero `COLLSCAN`) against a running database using:

```bash
mongosh mongodb://localhost:27017/biteexpress scripts/explain-queries.js
```

and via `MongoRepositoryIntegrationTest`.

### `countries`, `cuisines`, and `import_runs`

- `countries`: unique country name index (normalizes source `"Phillipines"` → `"Philippines"`)
- `cuisines`: unique cuisine name index
- `import_runs`: coordinates dataset ingestion (`zomato-kaggle-v4`) using an atomic MongoDB distributed lease (`ownerId`, `IN_PROGRESS`/`COMPLETED`/`FAILED`, periodic heartbeat renewal, expired-lease takeover, and bounded startup wait) so concurrent backend restarts neither duplicate work nor deadlock readiness probes.

## 4. Dataset Handling & Data Quality Safeguards

The supplied CSV (`9,551` restaurant rows) is copied into the backend classpath (`backend/src/main/resources/data/zomato.csv`). During ingestion and querying:

1. **Zero pricing (`Average Cost for two = 0`)**: 18 CSV rows contain `0` as a placeholder for unrecorded pricing. They are stored as `averageCostForTwo: null` (`UNKNOWN_COST` flag), rejected if `<= 0` on `POST`, and excluded from `maxCostForTwo` and `sort=cost` queries (preventing BSON `null`-before-number ordering from ranking unknown prices as cheapest).
2. **Placeholder & corrupt coordinates**: 497 rows with `(0, 0)`, 2 rows with a single zero (`(0, 28)`, `(174.779, 0)`), and 1 out-of-country corrupt record (`18419884` in New Delhi at `[34, 35]`) have `location` set to `null` (`MISSING_LOCATION` / `SUSPECT_COORDINATES`) so they stay searchable by name/city without corrupting `$geoNear` results.
3. **Unrated rows**: 2,148 rows with `Aggregate rating = 0.0` / `"Not rated"` (including 1,054 rows with `Votes > 0`) are tagged `rating.rated = false` (`UNRATED` flag) and excluded from ascending rating sort (`sort=rating&order=asc`).
4. **Mojibake & blank cuisines**: Repairs `"Pounds(\u008c£)"` → `"Pounds(£)"` across 80 rows plus Brazilian/Turkish encoding artifacts (`Brasília`, `São Paulo`, `Istanbul`, etc.), and handles 9 blank-cuisine rows as `[]` (`MISSING_CUISINES`).

## 5. API

Interactive OpenAPI / Swagger UI is available at `http://localhost:8080/swagger-ui.html`, and ready-to-run examples are in [requests.http](requests.http) and [docs/API.md](docs/API.md).

### Endpoints

- `POST /v1/restaurants` — Creates a restaurant record (`201 Created`).
- `GET /v1/restaurants/{id}` — Returns full restaurant details (`200 OK` / `404 Not Found`).
- `GET /v1/restaurants` — Structured discovery supporting `name`, `city`, `cuisine` (comma-separated), `keyword`, `minRating`, `maxCostForTwo`, `currency`, `latitude`, `longitude`, `maxDistanceKm`, `sort` (`rating`, `name`, `city`, `cuisines`, `cost`, `distance`), `order` (`asc`/`desc`), and pagination (`page`, `limit`, `hasNext`, `nextPage`).
- `GET /v1/restaurants/search` — Full parity with `GET /v1/restaurants` when `q` is omitted or combined with structured filters, plus natural-language query parsing via `q`.

Examples:

```bash
curl 'http://localhost:8080/v1/restaurants?city=Gurgaon&cuisine=South%20Indian&minRating=4&sort=rating&order=desc&limit=20'
curl 'http://localhost:8080/v1/restaurants?latitude=28.4595&longitude=77.0266&sort=distance&order=asc&limit=10'
curl 'http://localhost:8080/v1/restaurants/search?q=Best%20restaurants%20in%20Gurgaon%20with%20South%20Indian%20Food'
curl 'http://localhost:8080/v1/restaurants/search?q=Restaurants%20in%20Gurgaon%20under%20Rs.%201000%20for%20two'
curl 'http://localhost:8080/v1/restaurants/search?q=Nearest%20place%20that%20serves%20Vada%20Pav&latitude=28.4700&longitude=77.0400'
```

### Natural-Language Search Modes

`NaturalLanguageSearchService` supports two modes behind the same REST contract:

- **Optional Gemini Interactions API (`gemini-4-hydrogen`)**: When `GEMINI_API_KEY` is set in `.env` or environment variables, queries are parsed via `POST https://generativelanguage.googleapis.com/v1/interactions` (`store: false`, JSON Schema `response_format`) with an in-memory LRU cache and automatic fallback on any upstream error.
- **Deterministic Parser (Default / Zero-Key Mode)**: Extracts city/locality, cuisine/keyword, max cost, currency (`Rs.`/`INR` → `Indian Rupees(Rs.)`, `$`/`USD` → `Dollar($)`, `£`/`GBP` → `Pounds(£)`, `AED`, `BRL`), minimum rating, and sort/order deterministically without external dependencies.

For `nearest` / `closest` / `nearby` queries, request `latitude` and `longitude` are required (`400 Bad Request` otherwise) because the server cannot infer the caller's location. Similarly, cost filtering (`maxCostForTwo`) and `sort=cost` require an explicit or detected `currency` (`400 Bad Request` otherwise) so raw numbers from different currencies (e.g., INR vs. USD vs. IDR) are never compared as equivalent amounts.

## 5a. Observability & Driver Tuning

The MongoDB URI configures connection-pool and timeout defaults (`?maxPoolSize=50&connectTimeoutMS=2000&socketTimeoutMS=5000`), and repository queries enforce a 2-second server `maxTime` bound. Prometheus metrics are exposed at `/actuator/prometheus`. A k6 smoke test script is provided in [scripts/k6-smoke.js](scripts/k6-smoke.js).

## 6. Run on Localhost — Without Docker for the App

Prerequisites: Java 21, Maven 3.9+, Node.js 22+, npm 10+, and MongoDB 8.x on `localhost:27017` (or `docker run -d --name biteexpress-mongodb-local -p 27017:27017 mongo:8.0`).

Start backend from `backend/`:

```bash
mvn spring-boot:run
```

Start Vue 3 UI from `frontend/` (uses Vite dev proxy in `vite.config.js` forwarding `/api/*` to `http://localhost:8080`):

```bash
npm install
npm start
```

- Vue 3 UI: `http://localhost:4200`
- Backend API: `http://localhost:8080`
- Swagger UI: `http://localhost:8080/swagger-ui.html`
- Health probes: `http://localhost:8080/actuator/health/readiness`

## 7. Run with Docker Compose

From the repository root (optionally copy `.env.example` to `.env` to set `GEMINI_API_KEY`):

```bash
docker compose up --build
```

Stop containers while preserving persisted MongoDB data (`mongodb_data` volume):

```bash
docker compose down
```

Clean reset (deletes the `mongodb_data` volume and forces a fresh dataset import):

```bash
docker compose down -v
docker compose up --build
```

Start again:

```bash
docker compose up -d
```

Services:

- MongoDB: `localhost:27017`
- Backend: `localhost:8080`
- Vue 3 UI (Nginx serving `dist/` and proxying `/api/*` → `http://backend:8080/*`): `localhost:4200`

Check status and logs:

```bash
docker compose ps
docker compose logs -f backend
```

## 8. Tests & Code Quality

Backend formatting + unit, API, and Testcontainers MongoDB 8.0 integration tests (requires Docker):

```bash
cd backend
mvn -B spotless:check test
```

Frontend ESLint, Prettier, and production build:

```bash
cd frontend
npm run lint
npm run format:check
npm run build
```

## 9. Migration / Coexistence & Future Scope

See [docs/MIGRATION.md](docs/MIGRATION.md) for the relational-to-MongoDB CDC/outbox coexistence plan, shadow-read validation, and incremental rollout, and [docs/DESIGN.md](docs/DESIGN.md) for security, JWT tenant resolution, CSFLE, and global Atlas Zone Sharding architecture.

Intentional MVP boundaries and **Future Scope** (deferred beyond this assessment):

- **Cross-Currency Normalized Comparison & Live FX**: The MVP requires `currency` whenever filtering (`maxCostForTwo`) or sorting (`sort=cost`) by price, avoiding misleading raw cross-currency comparisons. When global cross-currency comparison is needed, introduce a precomputed reference currency field (e.g., `pricing.normalizedCostUsd`) with a documented FX rate source and timestamp, and later a live FX service.
- **Replica-Set Multi-Document ACID Transactions**: Docker Compose runs standalone `mongo:8.0`. During `POST /v1/restaurants`, `restaurants` persistence is primary and `cuisines.restaurantCount` updates use `BulkOperations` as an observable, non-fatal derived counter backed by aggregation-based `reconcileCuisineCatalog()`. If strict cross-collection atomicity becomes a business requirement, deploy a MongoDB replica set / sharded cluster and wrap writes in a multi-document transaction (or use Change Streams / an outbox).
- **Duplicate Restaurant Detection (`409 Conflict`)**: `POST /v1/restaurants` is intentionally permissive because chains and multi-branch restaurants legitimately share names and similar addresses. Branch/location-aware deduplication should be added only once product business rules are defined.
- **MongoDB Atlas Search, JWT Tenant Resolution & Compliance**: Full-text fuzzy retrieval, OAuth2/JWT tenant claims, CSFLE, and Atlas Zone Sharding for regional data residency.

