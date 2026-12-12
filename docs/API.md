# API Reference

All endpoints automatically apply the server-side default tenant (`DEFAULT_TENANT_ID = "biteexpress"`). Client-supplied tenant headers are intentionally not accepted; in production, `tenantId` will be resolved from authenticated JWT/security context claims.

Swagger UI is available at `http://localhost:8080/swagger-ui.html`.

## POST /v1/restaurants

Creates a restaurant record and returns `201 Created`.

- Required fields: `name`, `address`, `city`, `country`
- Optional fields: `locality`, `localityVerbose`, `countryCode`, `latitude`, `longitude`, `cuisines`, `averageCostForTwo` (must be `> 0` if provided; omit or `null` if unknown), `currency` (normalized to canonical storage format on write, e.g., `"INR"` / `"Rs."` → `"Indian Rupees(Rs.)"`), `priceRange` (`1–4`), `tableBooking`, `onlineDelivery`, `deliveringNow`, `switchToOrderMenu`, `averageRating` (`0.0–5.0`), `votes`, `ratingColor`, `ratingText`
- Coordinate rule (`POST`): `latitude` and `longitude` must be provided together (or both omitted), must be finite WGS-84 values (`latitude` in `[-90.0, 90.0]`, `longitude` in `[-180.0, 180.0]`), neither coordinate may be `0.0` (rejects both `(0, 0)` and single-zero placeholders), and when `countryCode=1` (India), coordinates must fall within India's bounding box (`latitude` in `[6.0, 38.0]`, `longitude` in `[67.0, 98.0]`).

## GET /v1/restaurants/{id}

Returns complete restaurant details (`200 OK`) or `404 Not Found` if the restaurant does not exist.

## GET /v1/restaurants

Structured discovery endpoint.

Supported query parameters:

- `name` (token and anchored prefix match)
- `city` (case- and accent-insensitive normalized match)
- `cuisine` (supports comma-separated multi-cuisine filtering, e.g. `North Indian,Chinese`)
- `keyword` (matches cuisine slugs, restaurant name, city, or locality tokens)
- `minRating` (`0.0–5.0`)
- `maxCostForTwo` (`>= 1`; requires `currency`; excludes restaurants with unknown/`null`/`0` pricing)
- `currency` (accepts aliases like `INR`, `Rs.`, `USD`, `GBP` or full strings like `Indian Rupees(Rs.)`; required whenever `maxCostForTwo` or `sort=cost` is used)
- `latitude` & `longitude` (must be provided together; finite WGS-84 bounds `[-90.0, 90.0]` / `[-180.0, 180.0]`)
- `maxDistanceKm` (`>= 0.0`, requires both `latitude` and `longitude`)
- `sort=rating|name|city|cuisines|cost|distance` (`sort=cost` requires `currency`; `sort=distance` requires `latitude` and `longitude`)
- `order=asc|desc`
- `page` (zero-based, `0–1000`, default `0`)
- `limit` (`1–100`, default `20`)

Data-quality & currency safeguards at query time:

- **Currency-aware cost filtering & sorting**: `maxCostForTwo` and `sort=cost` require an explicit `currency` parameter (or currency token in natural-language search such as `Rs.` / `INR` / `$` / `USD`) and return `400 Bad Request` when `currency` is omitted, preventing misleading raw numerical comparisons across currencies (e.g., USD vs. INR vs. IDR).
- `maxCostForTwo` and `sort=cost` exclude restaurants with unrecorded/`null` pricing (`pricing.averageCostForTwo > 0`) so missing prices never rank as the cheapest meals.
- `sort=rating&order=asc` (without `minRating`) excludes unrated (`0.0`) rows so unrated places do not bury genuinely low-rated restaurants.
- Distance sorting/filtering (`sort=distance` or `maxDistanceKm`) requires both `latitude` and `longitude` (valid WGS-84 bounds) and excludes restaurants whose source coordinates were missing or invalid (`location: null`). Note: unlike `POST`, `GET` permits any valid WGS-84 search origin and does not apply country bounding-box checks.

Pagination response fields (`GET /v1/restaurants` and `GET /v1/restaurants/search`):

- `results`: array of restaurants (`id`, `name`, `address`, `city`, `country`, `cuisines`, `averageRating`, `distanceKm`)
- `page`: zero-based page index
- `limit`: page size (default `20`, max `100`)
- `total`: total matching count
- `hasNext`: boolean indicating whether additional pages exist
- `nextPage`: next zero-based page number (`null` on the final page)

## GET /v1/restaurants/search

Supports full parity with `GET /v1/restaurants` (all structured filters, sorting, and pagination work when `q` is omitted or combined with `q`), and additionally supports natural-language query strings via `q`:

- Optional `q`: natural-language query string (parsed via Gemini `gemini-4-hydrogen` Interactions API when `GEMINI_API_KEY` is configured, with automatic fallback to the deterministic parser)
- Optional structured overrides: `name`, `city`, `cuisine`, `keyword`, `minRating`, `maxCostForTwo`, `currency`, `latitude`, `longitude`, `maxDistanceKm`, `sort`, `order`, `page`, `limit`

Examples:

```text
GET /v1/restaurants/search?q=Best+restaurants+in+Gurgaon+with+South+Indian+Food
GET /v1/restaurants/search?q=Restaurants+in+Gurgaon+under+Rs.+1000+for+two
GET /v1/restaurants/search?q=Nearest+place+that+serves+Vada+Pav&latitude=28.4700&longitude=77.0400
```

> Note: Proximity queries (`nearest`, `closest`, `nearby`, or `sort=distance`) require `latitude` and `longitude` in the request; omitting them returns `400 Bad Request` rather than guessing coordinates.

## Error format

```json
{
  "timestamp": "2026-12-09T23:00:00Z",
  "status": 400,
  "error": "Bad Request",
  "message": "latitude and longitude must be provided together"
}
```
