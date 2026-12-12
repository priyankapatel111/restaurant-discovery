# MongoDB Data Model

## Design principle

The restaurant discovery API is read-heavy. The `restaurants` document is therefore designed around the access patterns of the customer-facing API rather than copying the source CSV one-to-one.

## Collections

### 1. restaurants

Primary operational aggregate. Includes server-assigned `tenantId` (`DEFAULT_TENANT_ID = "biteexpress"`, reserved for future JWT/security-context resolution), `schemaVersion` (`1`), and `dataQualityFlags` for observability of sanitized source rows.

Embedded:

- `location` (GeoJSON `Point` `[longitude, latitude]`, or `null` when missing/invalid)
- `pricing` (`averageCostForTwo` stored as `null` when source CSV value is `<= 0`)
- `operations`
- `rating` (includes `rated: boolean` distinguishing `0.0 / "Not rated"` from scored restaurants)
- `cuisines[]` as small embedded references/snapshots

Normalized query/index fields:

- `nameNormalized`, `cityNormalized`, `primaryCuisineNormalized` (ASCII-folded lowercase for exact/prefix index scans without slow case-insensitive regexes)
- `nameTokens`, `cuisineSlugs`, `cuisineTokens`, `searchTokens` (multikey arrays enabling index-backed keyword and multi-cuisine lookup)

Indexes (all tenant-prefixed for multi-ISV isolation):

- `{tenantId: 1, location: "2dsphere"}`
- `{tenantId: 1, cityNormalized: 1, rating.average: -1}`
- `{tenantId: 1, cityNormalized: 1, cuisineSlugs: 1, rating.average: -1}`
- `{tenantId: 1, cuisineSlugs: 1, rating.average: -1}`
- `{tenantId: 1, cuisineTokens: 1, rating.average: -1}`
- `{tenantId: 1, searchTokens: 1, rating.average: -1}`
- `{tenantId: 1, nameTokens: 1}`
- `{tenantId: 1, nameNormalized: 1}`
- `{tenantId: 1, primaryCuisineNormalized: 1, rating.average: -1}`
- `{tenantId: 1, pricing.averageCostForTwo: 1}`
- `{tenantId: 1, pricing.currency: 1, pricing.averageCostForTwo: 1}`
- `{tenantId: 1, rating.average: -1}`

## Schema Versioning & Backward Compatibility

Every `restaurants` document stores `schemaVersion` (currently `1`) and is guarded by a collection-level `$jsonSchema` validator (`validationLevel: "strict"`). Future schema revisions can introduce additive optional fields and bump `schemaVersion` while application readers upcast `v1` documents lazily or via background backfill without downtime.

### 2. countries

Reference/master data derived from the supplied country-code mapping (correcting the source `"Phillipines"` typo to `"Philippines"`).

```json
{
  "_id": 1,
  "name": "India"
}
```

Restaurant documents retain `countryCode` and `country` as a denormalized snapshot so the discovery endpoint does not require a lookup on every request.

### 3. cuisines

Canonical cuisine taxonomy.

```json
{
  "_id": "south-indian",
  "name": "South Indian",
  "aliases": [],
  "restaurantCount": 1234
}
```

Restaurants embed the cuisine ID/name pair because that data is small and directly required by the discovery response.

### 4. import_runs

Operational metadata and atomic distributed lease for idempotent dataset ingestion (`ownerId`, `IN_PROGRESS`/`COMPLETED`/`FAILED`, periodic heartbeat renewal, and expired-lease recovery across concurrent multi-instance startups).

```json
{
  "_id": "zomato-kaggle-v4",
  "dataset": "zomato.csv",
  "tenantId": "biteexpress",
  "schemaVersion": 1,
  "processedRows": 9551,
  "status": "COMPLETED",
  "completedAt": "..."
}
```

## Future collections

- `restaurant_menus`: separate because menus are potentially large and change independently.
- `restaurant_reviews`: separate because review data is high-cardinality and write-heavy.
- `restaurant_events` / CDC metadata: for relational-to-MongoDB synchronization outside the MVP.

## Why not use `$lookup` on every request?

MongoDB supports references and `$lookup`, but the main restaurant discovery path should not need a join for small, stable reference values. The design uses denormalization intentionally: canonical reference collections exist for governance, while the restaurant aggregate contains the snapshot needed for fast reads.

## Data Quality Handling Summary

1. **Zero pricing (`Average Cost for two = 0`)**: 18 CSV rows have `0` cost; stored as `null` (`UNKNOWN_COST` flag) and excluded from `maxCostForTwo` / `sort=cost` queries so unknown pricing is never treated as a ₹0 meal.
2. **Placeholder & corrupt coordinates**: 497 `(0, 0)` rows, 2 single-zero rows (`(0, 28)`, `(174.779, 0)`), and 1 out-of-country corrupt test row (`18419884` in New Delhi at `[34, 35]`) have `location` set to `null` (`MISSING_LOCATION` / `SUSPECT_COORDINATES`) so they remain discoverable in non-geo queries without corrupting distance calculations.
3. **Unrated rows**: 2,148 rows with `Aggregate rating = 0.0` / `"Not rated"` (including 1,054 rows with `Votes > 0`) are marked `rating.rated = false` (`UNRATED` flag).
4. **Mojibake & blank cuisines**: Repairs `"Pounds(\u008c£)"` → `"Pounds(£)"` across 80 rows plus Brazilian/Turkish encoding artifacts (`Brasília`, `São Paulo`, `Istanbul`, etc.), and treats 9 blank-cuisine rows as `[]` (`MISSING_CUISINES`).

## Geospatial modeling

GeoJSON is stored as:

```json
"location": {
  "type": "Point",
  "coordinates": [longitude, latitude]
}
```

A tenant-prefixed `2dsphere` compound index (`{ tenantId: 1, location: "2dsphere" }`) supports `$geoNear`.
