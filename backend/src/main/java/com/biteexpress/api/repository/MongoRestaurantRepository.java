package com.biteexpress.api.repository;

import com.biteexpress.api.dto.RestaurantSearchRequest;
import com.biteexpress.api.model.RestaurantDocument;
import com.biteexpress.api.util.RestaurantTextNormalizer;
import com.mongodb.client.MongoCollection;
import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

@Repository
public class MongoRestaurantRepository implements RestaurantRepository {
    private static final long QUERY_TIMEOUT_SECONDS = 2L;

    private static final Map<String, String> SORT_FIELDS = Map.of(
            "rating", "rating.average",
            "averagerating", "rating.average",
            "name", "nameNormalized",
            "city", "cityNormalized",
            "cuisines", "primaryCuisineNormalized",
            "cuisine", "primaryCuisineNormalized",
            "cost", "pricing.averageCostForTwo",
            "averagecostfortwo", "pricing.averageCostForTwo"
    );

    private final MongoTemplate mongoTemplate;

    public MongoRestaurantRepository(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    @Override
    public RestaurantDocument save(RestaurantDocument restaurant) {
        return mongoTemplate.save(restaurant);
    }

    @Override
    public void incrementCuisineCatalog(List<RestaurantDocument.CuisineRef> cuisines) {
        if (cuisines == null || cuisines.isEmpty()) {
            return;
        }
        BulkOperations bulk = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, "cuisines");
        int ops = 0;
        for (RestaurantDocument.CuisineRef cuisine : cuisines) {
            if (cuisine.id() == null || cuisine.id().isBlank()) {
                continue;
            }
            bulk.upsert(
                    Query.query(Criteria.where("_id").is(cuisine.id())),
                    new Update().setOnInsert("name", cuisine.name())
                            .setOnInsert("aliases", List.of())
                            .inc("restaurantCount", 1L));
            ops++;
        }
        if (ops > 0) {
            bulk.execute();
        }
    }

    @Override
    public void reconcileCuisineCatalog() {
        MongoCollection<Document> restaurants = mongoTemplate.getCollection("restaurants");
        List<Document> pipeline = List.of(
                new Document("$unwind", "$cuisines"),
                new Document("$group", new Document("_id",
                        new Document("$ifNull", List.of("$cuisines._id", "$cuisines.id")))
                        .append("name", new Document("$first", "$cuisines.name"))
                        .append("restaurantCount", new Document("$sum", 1L)))
        );

        List<Document> aggregated = restaurants.aggregate(pipeline).into(new ArrayList<>());
        BulkOperations bulk = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, "cuisines");
        List<String> activeIds = new ArrayList<>(aggregated.size());
        int ops = 0;
        for (Document doc : aggregated) {
            String id = doc.getString("_id");
            String name = doc.getString("name");
            Number count = (Number) doc.get("restaurantCount");
            if (id == null || id.isBlank() || name == null || name.isBlank()) {
                continue;
            }
            activeIds.add(id);
            bulk.upsert(
                    Query.query(Criteria.where("_id").is(id)),
                    new Update().set("name", name)
                            .setOnInsert("aliases", List.of())
                            .set("restaurantCount", count == null ? 0L : count.longValue()));
            ops++;
        }
        if (ops > 0) {
            bulk.execute();
        }
        Query staleQuery = activeIds.isEmpty()
                ? new Query()
                : Query.query(Criteria.where("_id").nin(activeIds));
        mongoTemplate.updateMulti(staleQuery, new Update().set("restaurantCount", 0L), "cuisines");
    }

    @Override
    public Optional<RestaurantDocument> findById(String tenantId, String id) {
        Query query = Query.query(
                Criteria.where("_id").is(id).and("tenantId").is(resolveTenant(tenantId)))
                .maxTime(Duration.ofSeconds(QUERY_TIMEOUT_SECONDS));
        return Optional.ofNullable(mongoTemplate.findOne(query, RestaurantDocument.class));
    }

    @Override
    public SearchResult search(String tenantId, RestaurantSearchRequest request) {
        boolean hasLocation = request.latitude() != null && request.longitude() != null;
        String sortKey = normalizeSortKey(request.sort(), hasLocation ? "distance" : "rating");
        int direction = resolveDirection(sortKey, request.order());

        Criteria criteria = buildCriteria(resolveTenant(tenantId), request, sortKey, direction);
        int skip = request.pageOrDefault() * request.limitOrDefault();

        if (hasLocation) {
            return geoSearch(request, criteria, skip, sortKey, direction);
        }

        Query countQuery = Query.query(criteria).maxTime(Duration.ofSeconds(QUERY_TIMEOUT_SECONDS));
        long total = mongoTemplate.count(countQuery, RestaurantDocument.class);

        Query query = Query.query(criteria)
                .skip(skip)
                .limit(request.limitOrDefault())
                .maxTime(Duration.ofSeconds(QUERY_TIMEOUT_SECONDS));
        applySort(query, sortKey, direction);

        List<RestaurantDocument> docs = mongoTemplate.find(query, RestaurantDocument.class);
        return new SearchResult(
                docs.stream().map(r -> new RestaurantSearchItem(r, null)).toList(),
                total
        );
    }

    private SearchResult geoSearch(
            RestaurantSearchRequest request,
            Criteria criteria,
            int skip,
            String sortKey,
            int direction
    ) {
        MongoCollection<Document> collection = mongoTemplate.getCollection("restaurants");

        Document nearPoint = new Document("type", "Point")
                .append("coordinates", List.of(request.longitude(), request.latitude()));
        Document geoNearOptions = new Document()
                .append("near", nearPoint)
                .append("distanceField", "_distanceMeters")
                .append("spherical", true)
                .append("query", criteria.getCriteriaObject());

        if (request.maxDistanceKm() != null) {
            geoNearOptions.append("maxDistance", request.maxDistanceKm() * 1000.0);
        }

        Document geoNear = new Document("$geoNear", geoNearOptions);

        List<Document> dataPipeline = new ArrayList<>();
        // $geoNear already emits results in ascending distance order; avoid a redundant blocking $sort.
        if (!("distance".equals(sortKey) && direction == 1)) {
            dataPipeline.add(new Document("$sort", buildGeoSortDocument(sortKey, direction)));
        }
        dataPipeline.add(new Document("$skip", skip));
        dataPipeline.add(new Document("$limit", request.limitOrDefault()));

        Document facet = new Document("$facet", new Document()
                .append("metadata", List.of(new Document("$count", "total")))
                .append("data", dataPipeline));

        Document resultDoc = collection.aggregate(List.of(geoNear, facet))
                .maxTime(QUERY_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .first();

        if (resultDoc == null) {
            return new SearchResult(List.of(), 0L);
        }

        List<Document> metadata = resultDoc.getList("metadata", Document.class, List.of());
        long total = metadata.isEmpty() ? 0L : ((Number) metadata.getFirst().get("total")).longValue();

        List<Document> dataDocs = resultDoc.getList("data", Document.class, List.of());
        List<RestaurantSearchItem> items = new ArrayList<>(dataDocs.size());
        for (Document doc : dataDocs) {
            RestaurantDocument restaurant = mongoTemplate.getConverter().read(RestaurantDocument.class, doc);
            Number distance = (Number) doc.get("_distanceMeters");
            items.add(new RestaurantSearchItem(restaurant, distance == null ? null : distance.doubleValue()));
        }
        return new SearchResult(items, total);
    }

    private Document buildGeoSortDocument(String sortKey, int direction) {
        if ("distance".equals(sortKey)) {
            return new Document("_distanceMeters", direction).append("_id", 1);
        }
        String mongoField = resolveMongoSortField(sortKey);
        return new Document(mongoField, direction)
                .append("_distanceMeters", 1)
                .append("_id", 1);
    }

    private Criteria buildCriteria(String tenantId, RestaurantSearchRequest request, String sortKey, int direction) {
        List<Criteria> criteria = new ArrayList<>();
        criteria.add(Criteria.where("tenantId").is(tenantId));

        if (hasText(request.name())) {
            String normalizedName = RestaurantTextNormalizer.normalizeForSearch(request.name());
            List<String> tokens = RestaurantTextNormalizer.tokenize(request.name());
            String prefixRegex = "^" + RestaurantTextNormalizer.escapeRegex(normalizedName);
            if (!tokens.isEmpty()) {
                criteria.add(new Criteria().orOperator(
                        Criteria.where("nameTokens").all(tokens),
                        Criteria.where("nameNormalized").regex(prefixRegex)
                ));
            } else if (!normalizedName.isEmpty()) {
                criteria.add(Criteria.where("nameNormalized").regex(prefixRegex));
            }
        }

        if (hasText(request.city())) {
            criteria.add(Criteria.where("cityNormalized")
                    .is(RestaurantTextNormalizer.normalizeForSearch(request.city())));
        }

        if (hasText(request.cuisine())) {
            List<Criteria> cuisineBranches = Arrays.stream(request.cuisine().split(","))
                    .map(String::trim)
                    .filter(s -> !s.isBlank())
                    .map(this::buildCuisineMatchCriteria)
                    .toList();
            if (cuisineBranches.size() == 1) {
                criteria.add(cuisineBranches.getFirst());
            } else if (!cuisineBranches.isEmpty()) {
                criteria.add(new Criteria().orOperator(cuisineBranches));
            }
        }

        if (hasText(request.keyword())) {
            String slug = RestaurantTextNormalizer.slug(request.keyword());
            List<String> tokens = RestaurantTextNormalizer.tokenize(request.keyword());
            List<Criteria> keywordBranches = new ArrayList<>();
            if (!slug.isEmpty()) {
                keywordBranches.add(Criteria.where("cuisineSlugs").is(slug));
            }
            if (!tokens.isEmpty()) {
                keywordBranches.add(Criteria.where("searchTokens").all(tokens));
            }
            if (keywordBranches.size() == 1) {
                criteria.add(keywordBranches.getFirst());
            } else if (!keywordBranches.isEmpty()) {
                criteria.add(new Criteria().orOperator(keywordBranches));
            }
        }

        if (request.minRating() != null) {
            criteria.add(Criteria.where("rating.average").gte(request.minRating()));
        } else if (("rating".equals(sortKey) || "averagerating".equals(sortKey)) && direction == 1) {
            // Exclude unrated (0.0) restaurants when explicitly sorting lowest-to-highest rating.
            criteria.add(Criteria.where("rating.average").gt(0.0));
        }

        if (hasText(request.currency())) {
            criteria.add(Criteria.where("pricing.currency")
                    .is(RestaurantTextNormalizer.normalizeCurrencyFilter(request.currency())));
        }

        boolean sortingByCost = "cost".equals(sortKey) || "averagecostfortwo".equals(sortKey);
        if (request.maxCostForTwo() != null) {
            // Exclude unrecorded/missing cost (null or 0) so unknown pricing never satisfies "under X".
            criteria.add(Criteria.where("pricing.averageCostForTwo").gt(0).lte(request.maxCostForTwo()));
        } else if (sortingByCost) {
            // In BSON sort order, null/missing sorts before numbers; exclude unknown costs when sorting by cost.
            criteria.add(Criteria.where("pricing.averageCostForTwo").gt(0));
        }

        return new Criteria().andOperator(criteria);
    }

    private Criteria buildCuisineMatchCriteria(String cuisineTerm) {
        String slug = RestaurantTextNormalizer.slug(cuisineTerm);
        List<String> tokens = RestaurantTextNormalizer.tokenize(cuisineTerm);
        if (tokens.isEmpty()) {
            return Criteria.where("cuisineSlugs").is(slug);
        }
        return new Criteria().orOperator(
                Criteria.where("cuisineSlugs").is(slug),
                Criteria.where("cuisineTokens").all(tokens)
        );
    }

    private void applySort(Query query, String sortKey, int directionInt) {
        String mongoField = resolveMongoSortField(sortKey);
        Sort.Direction direction = directionInt == 1 ? Sort.Direction.ASC : Sort.Direction.DESC;
        if ("rating.average".equals(mongoField)) {
            query.with(Sort.by(direction, mongoField).and(Sort.by(Sort.Direction.ASC, "_id")));
        } else {
            query.with(Sort.by(direction, mongoField)
                    .and(Sort.by(Sort.Direction.DESC, "rating.average"))
                    .and(Sort.by(Sort.Direction.ASC, "_id")));
        }
    }

    private String resolveTenant(String tenantId) {
        return hasText(tenantId) ? tenantId.trim() : RestaurantDocument.DEFAULT_TENANT_ID;
    }

    private String normalizeSortKey(String rawSort, String defaultSort) {
        return rawSort == null || rawSort.isBlank()
                ? defaultSort
                : rawSort.trim().toLowerCase(Locale.ROOT);
    }

    private String resolveMongoSortField(String sortKey) {
        String field = SORT_FIELDS.get(sortKey);
        if (field == null) {
            throw new IllegalArgumentException("Unsupported sort field: " + sortKey);
        }
        return field;
    }

    private int resolveDirection(String sortKey, String rawOrder) {
        if (hasText(rawOrder)) {
            String normalized = rawOrder.trim().toLowerCase(Locale.ROOT);
            if ("asc".equals(normalized)) {
                return 1;
            }
            if ("desc".equals(normalized)) {
                return -1;
            }
            throw new IllegalArgumentException("order must be asc or desc");
        }
        return "rating".equals(sortKey) || "averagerating".equals(sortKey) ? -1 : 1;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
