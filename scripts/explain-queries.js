// Run with:
//   mongosh mongodb://localhost:27017/biteexpress scripts/explain-queries.js
// Verifies that primary discovery queries use IXSCAN / GEO_NEAR_2DSPHERE with zero COLLSCAN.

const TENANT_ID = "biteexpress";

function collectPlanDetails(planNode, stages = [], indexNames = []) {
  if (!planNode || typeof planNode !== "object") return { stages, indexNames };
  if (planNode.stage) stages.push(planNode.stage);
  if (planNode.indexName) indexNames.push(planNode.indexName);
  if (planNode.inputStage) collectPlanDetails(planNode.inputStage, stages, indexNames);
  if (Array.isArray(planNode.inputStages)) {
    for (const child of planNode.inputStages) collectPlanDetails(child, stages, indexNames);
  }
  if (planNode.winningPlan) collectPlanDetails(planNode.winningPlan, stages, indexNames);
  if (planNode.queryPlan) collectPlanDetails(planNode.queryPlan, stages, indexNames);
  if (Array.isArray(planNode.stages)) {
    for (const stage of planNode.stages) {
      if (stage.$cursor && stage.$cursor.queryPlanner) {
        collectPlanDetails(stage.$cursor.queryPlanner, stages, indexNames);
      }
      if (stage.$geoNear) stages.push("GEO_NEAR_2DSPHERE");
    }
  }
  return { stages, indexNames };
}

function assertIndexed(label, explainDoc, expectedStage = "IXSCAN", forbidBlockingSort = false) {
  const planner = explainDoc.queryPlanner || {};
  const stats = explainDoc.executionStats || {};
  const fromPlanner = collectPlanDetails(planner);
  const fromRoot = collectPlanDetails(explainDoc);
  const uniqueStages = [...new Set([...fromPlanner.stages, ...fromRoot.stages])];
  const uniqueIndexes = [...new Set([...fromPlanner.indexNames, ...fromRoot.indexNames])];

  print(`\n=== ${label} ===`);
  print(`Stages: ${uniqueStages.join(" -> ")}`);
  if (uniqueIndexes.length > 0) {
    print(`Indexes: ${uniqueIndexes.join(", ")}`);
  }
  if (stats.executionTimeMillis !== undefined) {
    print(`executionTimeMillis=${stats.executionTimeMillis}, nReturned=${stats.nReturned}, totalKeysExamined=${stats.totalKeysExamined}, totalDocsExamined=${stats.totalDocsExamined}`);
  }

  if (uniqueStages.includes("COLLSCAN")) {
    throw new Error(`Unexpected COLLSCAN detected for query: ${label}`);
  }
  if (!uniqueStages.includes(expectedStage)) {
    throw new Error(`Expected stage ${expectedStage} not found for query: ${label}. Found: ${uniqueStages.join(", ")}`);
  }
  if (forbidBlockingSort && uniqueStages.includes("SORT")) {
    throw new Error(`Unexpected blocking SORT stage detected for query: ${label}`);
  }
}

assertIndexed(
  "1. City + Rating discovery (Gurgaon top rated)",
  db.restaurants
    .find({ tenantId: TENANT_ID, cityNormalized: "gurgaon" })
    .sort({ "rating.average": -1, _id: 1 })
    .limit(20)
    .explain("executionStats"),
  "IXSCAN",
  false
);

assertIndexed(
  "2. City + Cuisine + Rating (Gurgaon South Indian)",
  db.restaurants
    .find({ tenantId: TENANT_ID, cityNormalized: "gurgaon", cuisineSlugs: "south-indian" })
    .sort({ "rating.average": -1, _id: 1 })
    .limit(20)
    .explain("executionStats"),
  "IXSCAN",
  false
);

assertIndexed(
  "3. Tokenized Keyword Search (Vada Pav)",
  db.restaurants
    .find({ tenantId: TENANT_ID, searchTokens: { $all: ["vada", "pav"] } })
    .sort({ "rating.average": -1, _id: 1 })
    .limit(20)
    .explain("executionStats"),
  "IXSCAN",
  false
);

assertIndexed(
  "4. Name Token / Prefix Search ($or nameTokens + ^prefix regex)",
  db.restaurants
    .find({
      tenantId: TENANT_ID,
      $or: [
        { nameTokens: { $all: ["haldiram"] } },
        { nameNormalized: /^haldiram/ }
      ]
    })
    .limit(20)
    .explain("executionStats"),
  "IXSCAN",
  false
);

assertIndexed(
  "5. Currency + Cost range filter (INR under 1000, excluding 0/null)",
  db.restaurants
    .find({
      tenantId: TENANT_ID,
      "pricing.currency": "Indian Rupees(Rs.)",
      "pricing.averageCostForTwo": { $gt: 0, $lte: 1000 }
    })
    .sort({ "pricing.averageCostForTwo": 1, "rating.average": -1, _id: 1 })
    .limit(20)
    .explain("executionStats"),
  "IXSCAN",
  false
);

assertIndexed(
  "6. Multi-Cuisine $or filter (North Indian, Chinese)",
  db.restaurants
    .find({
      tenantId: TENANT_ID,
      $or: [
        { cuisineSlugs: "north-indian" },
        { cuisineSlugs: "chinese" }
      ]
    })
    .sort({ "rating.average": -1, _id: 1 })
    .limit(20)
    .explain("executionStats"),
  "IXSCAN",
  false
);

assertIndexed(
  "7. Geospatial Proximity ($geoNear + tenantId + cityNormalized)",
  db.restaurants.explain("executionStats").aggregate([
    {
      $geoNear: {
        near: { type: "Point", coordinates: [77.0266, 28.4595] },
        distanceField: "_distanceMeters",
        spherical: true,
        query: { tenantId: TENANT_ID, cityNormalized: "gurgaon" }
      }
    },
    { $limit: 20 }
  ]),
  "GEO_NEAR_2DSPHERE",
  true
);

print("\nAll key queries verified with expected index stages (0 COLLSCAN).");
