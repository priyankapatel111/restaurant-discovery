package com.biteexpress.api.config;

import com.mongodb.MongoCommandException;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.CreateCollectionOptions;
import com.mongodb.client.model.ValidationAction;
import com.mongodb.client.model.ValidationLevel;
import com.mongodb.client.model.ValidationOptions;
import org.bson.Document;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.CompoundIndexDefinition;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.IndexInfo;
import org.springframework.data.mongodb.core.index.IndexOperations;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Configuration
public class MongoDatabaseInitializer {

    private static final int NAMESPACE_EXISTS_ERROR = 48;

    private static final Set<String> LEGACY_INDEXES = Set.of(
            "location_2d",
            "location_2dsphere",
            "city_1_rating.average_-1",
            "city_1_cuisines.name_1_rating.average_-1",
            "cuisines.name_1",
            "name_1",
            "cityNormalized_1_rating.average_-1",
            "cityNormalized_1_cuisineSlugs_1_rating.average_-1",
            "cuisineSlugs_1_rating.average_-1",
            "cuisineTokens_1_rating.average_-1",
            "searchTokens_1_rating.average_-1",
            "nameTokens_1",
            "nameNormalized_1",
            "primaryCuisineNormalized_1_rating.average_-1",
            "pricing.averageCostForTwo_1",
            "rating.average_-1"
    );

    @Bean
    @Order(1)
    ApplicationRunner initializeMongoDatabase(MongoTemplate mongoTemplate) {
        return args -> {
            ensureCollections(mongoTemplate.getDb());
            ensureIndexes(mongoTemplate);
        };
    }

    private void ensureCollections(MongoDatabase db) {
        ensureCollection(db, "restaurants", restaurantValidator());
        ensureCollection(db, "countries", countryValidator());
        ensureCollection(db, "cuisines", cuisineValidator());
    }

    private void ensureCollection(MongoDatabase db, String name, Document validator) {
        boolean exists = db.listCollectionNames().into(new ArrayList<>()).contains(name);
        if (!exists) {
            try {
                db.createCollection(name, new CreateCollectionOptions()
                        .validationOptions(new ValidationOptions()
                                .validator(validator)
                                .validationAction(ValidationAction.ERROR)
                                .validationLevel(ValidationLevel.STRICT)));
                return;
            } catch (MongoCommandException ex) {
                if (ex.getErrorCode() != NAMESPACE_EXISTS_ERROR) {
                    throw ex;
                }
            }
        }
        db.runCommand(new Document("collMod", name)
                .append("validator", validator)
                .append("validationAction", "error")
                .append("validationLevel", "strict"));
    }

    private void ensureIndexes(MongoTemplate mongoTemplate) {
        IndexOperations restaurants = mongoTemplate.indexOps("restaurants");
        for (IndexInfo index : restaurants.getIndexInfo()) {
            if (LEGACY_INDEXES.contains(index.getName())) {
                restaurants.dropIndex(index.getName());
            }
        }

        restaurants.createIndex(new CompoundIndexDefinition(
                new Document("tenantId", 1).append("location", "2dsphere")));
        restaurants.createIndex(new Index().on("tenantId", Sort.Direction.ASC)
                .on("cityNormalized", Sort.Direction.ASC)
                .on("rating.average", Sort.Direction.DESC));
        restaurants.createIndex(new Index().on("tenantId", Sort.Direction.ASC)
                .on("cityNormalized", Sort.Direction.ASC)
                .on("cuisineSlugs", Sort.Direction.ASC)
                .on("rating.average", Sort.Direction.DESC));
        restaurants.createIndex(new Index().on("tenantId", Sort.Direction.ASC)
                .on("cuisineSlugs", Sort.Direction.ASC)
                .on("rating.average", Sort.Direction.DESC));
        restaurants.createIndex(new Index().on("tenantId", Sort.Direction.ASC)
                .on("cuisineTokens", Sort.Direction.ASC)
                .on("rating.average", Sort.Direction.DESC));
        restaurants.createIndex(new Index().on("tenantId", Sort.Direction.ASC)
                .on("searchTokens", Sort.Direction.ASC)
                .on("rating.average", Sort.Direction.DESC));
        restaurants.createIndex(new Index().on("tenantId", Sort.Direction.ASC)
                .on("nameTokens", Sort.Direction.ASC));
        restaurants.createIndex(new Index().on("tenantId", Sort.Direction.ASC)
                .on("nameNormalized", Sort.Direction.ASC));
        restaurants.createIndex(new Index().on("tenantId", Sort.Direction.ASC)
                .on("primaryCuisineNormalized", Sort.Direction.ASC)
                .on("rating.average", Sort.Direction.DESC));
        restaurants.createIndex(new Index().on("tenantId", Sort.Direction.ASC)
                .on("pricing.averageCostForTwo", Sort.Direction.ASC));
        restaurants.createIndex(new Index().on("tenantId", Sort.Direction.ASC)
                .on("pricing.currency", Sort.Direction.ASC)
                .on("pricing.averageCostForTwo", Sort.Direction.ASC));
        restaurants.createIndex(new Index().on("tenantId", Sort.Direction.ASC)
                .on("rating.average", Sort.Direction.DESC));

        mongoTemplate.indexOps("countries")
                .createIndex(new Index().on("name", Sort.Direction.ASC).unique());
        mongoTemplate.indexOps("cuisines")
                .createIndex(new Index().on("name", Sort.Direction.ASC).unique());
    }

    private Document restaurantValidator() {
        return new Document("$jsonSchema", new Document("bsonType", "object")
                .append("required", List.of("_id", "tenantId", "schemaVersion", "name", "city", "country", "cuisines", "rating"))
                .append("properties", new Document()
                        .append("_id", new Document("bsonType", "string"))
                        .append("tenantId", new Document("bsonType", "string"))
                        .append("schemaVersion", new Document("bsonType", List.of("int", "long")))
                        .append("name", new Document("bsonType", "string"))
                        .append("city", new Document("bsonType", "string"))
                        .append("country", new Document("bsonType", "string"))
                        .append("countryCode", new Document("bsonType", List.of("int", "long", "double", "decimal", "null")))
                        .append("cuisines", new Document("bsonType", "array"))
                        .append("dataQualityFlags", new Document("bsonType", "array"))
                        .append("nameNormalized", new Document("bsonType", "string"))
                        .append("cityNormalized", new Document("bsonType", "string"))
                        .append("primaryCuisineNormalized", new Document("bsonType", "string"))
                        .append("nameTokens", new Document("bsonType", "array"))
                        .append("cuisineSlugs", new Document("bsonType", "array"))
                        .append("cuisineTokens", new Document("bsonType", "array"))
                        .append("searchTokens", new Document("bsonType", "array"))
                        .append("pricing", new Document("bsonType", List.of("object", "null"))
                                .append("properties", new Document()
                                        .append("averageCostForTwo", new Document("bsonType", List.of("int", "long", "null")))
                                        .append("currency", new Document("bsonType", List.of("string", "null")))
                                        .append("priceRange", new Document("bsonType", List.of("int", "long", "null")))))
                        .append("location", new Document("bsonType", List.of("object", "null"))
                                .append("properties", new Document()
                                        .append("type", new Document("bsonType", "string"))
                                        .append("coordinates", new Document("bsonType", "array"))))
                        .append("rating", new Document("bsonType", "object")
                                .append("properties", new Document()
                                        .append("average", new Document("bsonType", List.of("double", "int", "long", "decimal")))
                                        .append("votes", new Document("bsonType", List.of("int", "long")))
                                        .append("rated", new Document("bsonType", "bool"))))));
    }

    private Document countryValidator() {
        return new Document("$jsonSchema", new Document("bsonType", "object")
                .append("required", List.of("_id", "name"))
                .append("properties", new Document()
                        .append("_id", new Document("bsonType", "int"))
                        .append("name", new Document("bsonType", "string"))));
    }

    private Document cuisineValidator() {
        return new Document("$jsonSchema", new Document("bsonType", "object")
                .append("required", List.of("_id", "name", "restaurantCount"))
                .append("properties", new Document()
                        .append("_id", new Document("bsonType", "string"))
                        .append("name", new Document("bsonType", "string"))
                        .append("aliases", new Document("bsonType", "array"))
                        .append("restaurantCount", new Document("bsonType", List.of("int", "long")))));
    }
}
