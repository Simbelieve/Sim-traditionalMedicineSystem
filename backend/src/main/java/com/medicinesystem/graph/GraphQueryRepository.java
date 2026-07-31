package com.medicinesystem.graph;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medicinesystem.config.AppCacheProperties;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Record;
import org.neo4j.driver.Result;
import org.neo4j.driver.SessionConfig;
import org.neo4j.driver.Value;
import org.neo4j.driver.Values;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Repository
public class GraphQueryRepository {
    private static final Logger log = LoggerFactory.getLogger(GraphQueryRepository.class);
    private static final Duration LOCK_TTL = Duration.ofSeconds(5);
    private static final Duration LOCK_RETRY_INTERVAL = Duration.ofMillis(50);
    private static final int LOCK_MAX_RETRIES = 10;

    private final Driver driver;
    private final GraphSchemaLoader schemaLoader;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final AppCacheProperties cacheProps;

    public GraphQueryRepository(
            Driver driver,
            GraphSchemaLoader schemaLoader,
            StringRedisTemplate redis,
            ObjectMapper objectMapper,
            AppCacheProperties cacheProps
    ) {
        this.driver = driver;
        this.schemaLoader = schemaLoader;
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.cacheProps = cacheProps;
    }

    public record SyndromeScore(String label, double confidence) {}

    // ========== 分布式锁工具（基于 SETNX） ==========

    private String lockKey(String cacheKey) {
        return "graph:lock:" + cacheKey;
    }

    private String tryLock(String resourceKey) {
        String lockValue = UUID.randomUUID().toString();
        try {
            Boolean ok = redis.opsForValue().setIfAbsent(resourceKey, lockValue, LOCK_TTL);
            if (Boolean.TRUE.equals(ok)) {
                return lockValue;
            }
        } catch (Exception e) {
            log.warn("Redis SETNX lock acquire failed for key={}: {}", resourceKey, e.getMessage());
        }
        return null;
    }

    private void unlock(String resourceKey, String lockValue) {
        try {
            String cur = redis.opsForValue().get(resourceKey);
            if (lockValue.equals(cur)) {
                redis.delete(resourceKey);
            }
        } catch (Exception e) {
            log.warn("Redis unlock failed for key={}: {}", resourceKey, e.getMessage());
        }
    }

    private String readCacheRaw(String cacheKey) {
        try {
            String v = redis.opsForValue().get(cacheKey);
            if (v != null && !v.isBlank()) {
                return v;
            }
        } catch (Exception e) {
            log.warn("Redis cache read failed for key={}: {}", cacheKey, e.getMessage());
        }
        return null;
    }

    private void writeCache(String cacheKey, Object data) {
        try {
            redis.opsForValue().set(cacheKey, objectMapper.writeValueAsString(data),
                    Duration.ofSeconds(cacheProps.getNeo4jTtlSeconds()));
        } catch (Exception e) {
            log.warn("Redis cache write failed for key={}: {}", cacheKey, e.getMessage());
        }
    }

    /** 单体查询：先读缓存，miss 后加锁查 Neo4j，防缓存击穿 */
    private List<SyndromeScore> fetchScoresWithLock(String cacheKey, java.util.function.Supplier<List<SyndromeScore>> loader) {
        String raw = readCacheRaw(cacheKey);
        if (raw != null) {
            try { return objectMapper.readValue(raw, new TypeReference<List<SyndromeScore>>() {}); }
            catch (Exception e) { log.warn("Cache deserialization failed for key {}: {}", cacheKey, e.getMessage()); }
        }

        String lockResource = lockKey(cacheKey);
        String lockValue = tryLock(lockResource);
        if (lockValue != null) {
            try {
                List<SyndromeScore> result = loader.get();
                writeCache(cacheKey, result);
                return result;
            } finally {
                unlock(lockResource, lockValue);
            }
        }

        for (int i = 0; i < LOCK_MAX_RETRIES; i++) {
            try { Thread.sleep(LOCK_RETRY_INTERVAL.toMillis()); } catch (InterruptedException e) {
                Thread.currentThread().interrupt(); break;
            }
            raw = readCacheRaw(cacheKey);
            if (raw != null) {
                try { return objectMapper.readValue(raw, new TypeReference<List<SyndromeScore>>() {}); }
                catch (Exception e) { log.warn("Cache retry deserialization failed: {}", e.getMessage()); }
            }
        }

        List<SyndromeScore> fallback = loader.get();
        writeCache(cacheKey, fallback);
        return fallback;
    }

    // ========== 症状 -> 证候分数（单体，带防击穿） ==========

    public List<SyndromeScore> syndromeScoresForSymptom(String symptom) {
        if (symptom == null || symptom.isBlank()) {
            throw new IllegalArgumentException("symptom is empty");
        }
        String cacheKey = "graph:syndromeScores:v1:" + symptom;
        return fetchScoresWithLock(cacheKey, () -> loadSyndromeScoresForSymptom(symptom));
    }

    private List<SyndromeScore> loadSyndromeScoresForSymptom(String symptom) {
        GraphSchema schema = schemaLoader.load();
        GraphSchema.NodeSpec sNode = schema.getNodes().get("Symptom");
        GraphSchema.NodeSpec yNode = schema.getNodes().get("Syndrome");
        GraphSchema.NodeSpec pNode = schema.getNodes().get("Prescription");
        GraphSchema.RelSpec s2y = schema.getRelationships().get("symptomToSyndrome");
        GraphSchema.RelSpec y2p = schema.getRelationships().get("syndromeToPrescription");
        if (sNode == null || yNode == null || pNode == null || s2y == null || y2p == null) {
            throw new IllegalStateException("graph schema missing Symptom/Syndrome/Prescription mapping");
        }

        String cypher = """
                MATCH (s:`%s` {`%s`: $symptom})-[:`%s`]->(y:`%s`)
                OPTIONAL MATCH (y)-[:`%s`]->(p:`%s`)
                RETURN y.`%s` AS syndrome, count(p) AS prescriptionHits
                """.formatted(
                sNode.getLabel(), sNode.getNameProperty(),
                s2y.getType(),
                yNode.getLabel(),
                y2p.getType(),
                pNode.getLabel(),
                yNode.getNameProperty()
        );

        record Temp(String label, long hits) {}
        List<Temp> temps = new ArrayList<>();
        try {
            try (var session = driver.session(SessionConfig.defaultConfig())) {
                session.executeRead(tx -> {
                    Result r = tx.run(cypher, Values.parameters("symptom", symptom));
                    while (r.hasNext()) {
                        Record rec = r.next();
                        String synd = rec.get("syndrome").asString("");
                        long hits = rec.get("prescriptionHits").asLong(0L);
                        temps.add(new Temp(synd, hits));
                    }
                    return null;
                });
            }
        } catch (Exception e) {
            log.warn("Neo4j query failed for syndromeScoresForSymptom({}): {}", symptom, e.getMessage());
            return List.of();
        }

        long maxHits = temps.stream().mapToLong(Temp::hits).max().orElse(0L);
        return temps.stream()
                .map(x -> new SyndromeScore(x.label(), maxHits <= 0 ? 0.0 : (x.hits() / (double) maxHits)))
                .sorted(Comparator.comparingDouble(SyndromeScore::confidence).reversed())
                .toList();
    }

    // ========== 多症状批量查证候分数（multiGet + 批量 Neo4j + 批量回写） ==========

    public List<SyndromeScore> syndromeScoresForSymptoms(List<String> symptoms) {
        if (symptoms == null || symptoms.isEmpty()) {
            return List.of();
        }

        // 1. 批量读缓存
        List<String> cacheKeys = symptoms.stream()
                .map(s -> "graph:syndromeScores:v1:" + s)
                .toList();
        List<String> cachedValues;
        try {
            cachedValues = redis.opsForValue().multiGet(cacheKeys);
            if (cachedValues == null) cachedValues = List.of();
        } catch (Exception e) {
            cachedValues = Collections.nCopies(cacheKeys.size(), null);
        }

        List<String> missedSymptoms = new ArrayList<>();
        java.util.Map<String, List<SyndromeScore>> hitMap = new java.util.HashMap<>();

        for (int i = 0; i < symptoms.size(); i++) {
            String val = i < cachedValues.size() ? cachedValues.get(i) : null;
            if (val != null && !val.isBlank()) {
                try {
                    List<SyndromeScore> parsed = objectMapper.readValue(val, new TypeReference<List<SyndromeScore>>() {});
                    hitMap.put(symptoms.get(i), parsed);
                } catch (Exception e) {
                    missedSymptoms.add(symptoms.get(i));
                }
            } else {
                missedSymptoms.add(symptoms.get(i));
            }
        }

        // 2. 未命中 → 合并一次 Neo4j 批量查询
        if (!missedSymptoms.isEmpty()) {
            GraphSchema schema = schemaLoader.load();
            GraphSchema.NodeSpec sNode = schema.getNodes().get("Symptom");
            GraphSchema.NodeSpec yNode = schema.getNodes().get("Syndrome");
            GraphSchema.NodeSpec pNode = schema.getNodes().get("Prescription");
            GraphSchema.RelSpec s2y = schema.getRelationships().get("symptomToSyndrome");
            GraphSchema.RelSpec y2p = schema.getRelationships().get("syndromeToPrescription");
            if (sNode == null || yNode == null || pNode == null || s2y == null || y2p == null) {
                throw new IllegalStateException("graph schema missing Symptom/Syndrome/Prescription mapping");
            }

            String cypher = """
                    MATCH (s:`%s`) WHERE s.`%s` IN $symptoms
                    MATCH (s)-[:`%s`]->(y:`%s`)
                    OPTIONAL MATCH (y)-[:`%s`]->(p:`%s`)
                    RETURN s.`%s` AS symptom, y.`%s` AS syndrome, count(p) AS prescriptionHits
                    """.formatted(
                    sNode.getLabel(), sNode.getNameProperty(),
                    s2y.getType(),
                    yNode.getLabel(),
                    y2p.getType(),
                    pNode.getLabel(),
                    sNode.getNameProperty(),
                    yNode.getNameProperty()
            );

            record BatchTemp(String label, long hits) {}
            java.util.Map<String, List<BatchTemp>> grouped = new java.util.HashMap<>();
            try {
                try (var session = driver.session(SessionConfig.defaultConfig())) {
                    session.executeRead(tx -> {
                        Result r = tx.run(cypher, Values.parameters("symptoms", missedSymptoms));
                        while (r.hasNext()) {
                            Record rec = r.next();
                            String sym = rec.get("symptom").asString("");
                            String synd = rec.get("syndrome").asString("");
                            long hits = rec.get("prescriptionHits").asLong(0L);
                            grouped.computeIfAbsent(sym, k -> new ArrayList<>()).add(new BatchTemp(synd, hits));
                        }
                        return null;
                    });
                }
            } catch (Exception e) {
                log.warn("Neo4j batch query failed for syndromeScoresForSymptoms: {}", e.getMessage());
            }

            for (String sym : missedSymptoms) {
                List<BatchTemp> temps = grouped.getOrDefault(sym, List.of());
                long maxHits = temps.stream().mapToLong(BatchTemp::hits).max().orElse(0L);
                List<SyndromeScore> scores = temps.stream()
                        .map(x -> new SyndromeScore(x.label(), maxHits <= 0 ? 0.0 : (x.hits() / (double) maxHits)))
                        .sorted(Comparator.comparingDouble(SyndromeScore::confidence).reversed())
                        .toList();
                hitMap.put(sym, scores);
                writeCache("graph:syndromeScores:v1:" + sym, scores);
            }
        }

        // 3. 跨症状取置信度最大值聚合
        java.util.Map<String, Double> aggregated = new java.util.HashMap<>();
        for (java.util.Map.Entry<String, List<SyndromeScore>> entry : hitMap.entrySet()) {
            for (SyndromeScore ss : entry.getValue()) {
                aggregated.merge(ss.label(), ss.confidence(), Double::max);
            }
        }

        return aggregated.entrySet().stream()
                .map(e -> new SyndromeScore(e.getKey(), e.getValue()))
                .sorted(Comparator.comparingDouble(SyndromeScore::confidence).reversed())
                .toList();
    }

    // ========== 单证候 -> 方剂列表 ==========

    public List<String> prescriptionsForSyndrome(String syndrome) {
        if (syndrome == null || syndrome.isBlank()) {
            throw new IllegalArgumentException("syndrome is empty");
        }

        String cacheKey = "graph:prescriptions:v1:" + syndrome;
        String raw = readCacheRaw(cacheKey);
        if (raw != null) {
            try { return objectMapper.readValue(raw, new TypeReference<List<String>>() {}); }
            catch (Exception e) { log.warn("Cache deserialization failed for key {}: {}", cacheKey, e.getMessage()); }
        }

        GraphSchema schema = schemaLoader.load();
        GraphSchema.NodeSpec yNode = schema.getNodes().get("Syndrome");
        GraphSchema.NodeSpec pNode = schema.getNodes().get("Prescription");
        GraphSchema.RelSpec y2p = schema.getRelationships().get("syndromeToPrescription");
        if (yNode == null || pNode == null || y2p == null) {
            throw new IllegalStateException("graph schema missing syndrome->prescription mapping");
        }

        String cypher = """
                MATCH (y:`%s` {`%s`: $syndrome})-[:`%s`]->(p:`%s`)
                RETURN DISTINCT p.`%s` AS prescription
                ORDER BY prescription
                """.formatted(
                yNode.getLabel(), yNode.getNameProperty(),
                y2p.getType(),
                pNode.getLabel(),
                pNode.getNameProperty()
        );

        List<String> out = new ArrayList<>();
        try {
            try (var session = driver.session(SessionConfig.defaultConfig())) {
                session.executeRead(tx -> {
                    Result r = tx.run(cypher, Values.parameters("syndrome", syndrome));
                    while (r.hasNext()) {
                        out.add(r.next().get("prescription").asString(""));
                    }
                    return null;
                });
            }
        } catch (Exception e) {
            log.warn("Neo4j query failed for prescriptionsForSyndrome({}): {}", syndrome, e.getMessage());
            return List.of();
        }

        writeCache(cacheKey, out);
        return out;
    }

    // ========== 单证候 -> 症状列表 ==========

    public List<String> symptomsForSyndrome(String syndrome) {
        if (syndrome == null || syndrome.isBlank()) {
            throw new IllegalArgumentException("syndrome is empty");
        }

        String cacheKey = "graph:symptoms:syndrome:v1:" + syndrome;
        String raw = readCacheRaw(cacheKey);
        if (raw != null) {
            try { return objectMapper.readValue(raw, new TypeReference<List<String>>() {}); }
            catch (Exception e) { log.warn("Cache deserialization failed for key {}: {}", cacheKey, e.getMessage()); }
        }

        GraphSchema schema = schemaLoader.load();
        GraphSchema.NodeSpec sNode = schema.getNodes().get("Symptom");
        GraphSchema.NodeSpec yNode = schema.getNodes().get("Syndrome");
        GraphSchema.RelSpec s2y = schema.getRelationships().get("symptomToSyndrome");
        if (sNode == null || yNode == null || s2y == null) {
            throw new IllegalStateException("graph schema missing symptom<-syndrome mapping");
        }

        String cypher = """
                MATCH (s:`%s`)-[:`%s`]->(y:`%s` {`%s`: $syndrome})
                RETURN DISTINCT s.`%s` AS symptom
                ORDER BY symptom
                """.formatted(
                sNode.getLabel(),
                s2y.getType(),
                yNode.getLabel(),
                yNode.getNameProperty(),
                sNode.getNameProperty()
        );

        List<String> out = new ArrayList<>();
        try {
            try (var session = driver.session(SessionConfig.defaultConfig())) {
                session.executeRead(tx -> {
                    Result r = tx.run(cypher, Values.parameters("syndrome", syndrome));
                    while (r.hasNext()) {
                        out.add(r.next().get("symptom").asString(""));
                    }
                    return null;
                });
            }
        } catch (Exception e) {
            log.warn("Neo4j query failed for symptomsForSyndrome({}): {}", syndrome, e.getMessage());
            return List.of();
        }

        writeCache(cacheKey, out);
        return out;
    }

    // ========== 单方剂 -> 药材列表 ==========

    public List<String> herbsForPrescription(String prescription) {
        if (prescription == null || prescription.isBlank()) {
            throw new IllegalArgumentException("prescription is empty");
        }
        GraphSchema schema = schemaLoader.load();
        GraphSchema.NodeSpec pNode = schema.getNodes().get("Prescription");
        GraphSchema.NodeSpec hNode = schema.getNodes().get("Herb");
        GraphSchema.RelSpec p2h = schema.getRelationships().get("prescriptionToHerb");
        if (pNode == null || hNode == null || p2h == null) {
            throw new IllegalStateException("graph schema missing prescription->herb mapping");
        }

        String cypher = """
                MATCH (p:`%s` {`%s`: $prescription})-[:`%s`]->(h:`%s`)
                RETURN DISTINCT h.`%s` AS herb
                ORDER BY herb
                """.formatted(
                pNode.getLabel(), pNode.getNameProperty(),
                p2h.getType(),
                hNode.getLabel(),
                hNode.getNameProperty()
        );

        List<String> out = new ArrayList<>();
        try {
            try (var session = driver.session(SessionConfig.defaultConfig())) {
                session.executeRead(tx -> {
                    Result r = tx.run(cypher, Values.parameters("prescription", prescription));
                    while (r.hasNext()) {
                        out.add(r.next().get("herb").asString(""));
                    }
                    return null;
                });
            }
        } catch (Exception e) {
            log.warn("Neo4j query failed for herbsForPrescription({}): {}", prescription, e.getMessage());
            return List.of();
        }
        return out;
    }

    // ========== 症状列表 ==========

    public List<String> listSymptoms(int limit) {
        final int finalLimit = (limit <= 0 || limit > 5000) ? 5000 : limit;

        String cacheKey = "graph:symptoms:list:v1:" + finalLimit;
        String raw = readCacheRaw(cacheKey);
        if (raw != null) {
            try { return objectMapper.readValue(raw, new TypeReference<List<String>>() {}); }
            catch (Exception e) { log.warn("Cache deserialization failed for key {}: {}", cacheKey, e.getMessage()); }
        }

        GraphSchema schema = schemaLoader.load();
        GraphSchema.NodeSpec sNode = schema.getNodes().get("Symptom");
        if (sNode == null) {
            throw new IllegalStateException("graph schema missing Symptom node");
        }

        String cypher = """
                MATCH (s:`%s`)
                RETURN DISTINCT s.`%s` AS symptom
                ORDER BY symptom
                LIMIT $limit
                """.formatted(sNode.getLabel(), sNode.getNameProperty());

        List<String> out = new ArrayList<>();
        try {
            try (var session = driver.session(SessionConfig.defaultConfig())) {
                session.executeRead(tx -> {
                    Result r = tx.run(cypher, Values.parameters("limit", finalLimit));
                    while (r.hasNext()) {
                        out.add(r.next().get("symptom").asString(""));
                    }
                    return null;
                });
            }
        } catch (Exception e) {
            log.warn("Neo4j query failed for listSymptoms: {}", e.getMessage());
            return List.of();
        }

        writeCache(cacheKey, out);
        return out;
    }

    // ========== 单证候 -> 方剂详情 ==========

    public record PrescriptionDetail(
            String name,
            List<String> herbs,
            String indication,
            String syndrome,
            double confidence
    ) {}

    public List<PrescriptionDetail> prescriptionDetailsForSyndrome(String syndrome, int limit) {
        if (syndrome == null || syndrome.isBlank()) {
            return List.of();
        }

        String cacheKey = "graph:prescriptionDetails:v1:" + syndrome + ":" + limit;
        String raw = readCacheRaw(cacheKey);
        if (raw != null) {
            try { return objectMapper.readValue(raw, new TypeReference<List<PrescriptionDetail>>() {}); }
            catch (Exception e) { log.warn("Cache deserialization failed for key {}: {}", cacheKey, e.getMessage()); }
        }

        GraphSchema schema = schemaLoader.load();
        GraphSchema.NodeSpec yNode = schema.getNodes().get("Syndrome");
        GraphSchema.NodeSpec pNode = schema.getNodes().get("Prescription");
        GraphSchema.NodeSpec hNode = schema.getNodes().get("Herb");
        GraphSchema.RelSpec y2p = schema.getRelationships().get("syndromeToPrescription");
        GraphSchema.RelSpec p2h = schema.getRelationships().get("prescriptionToHerb");

        if (yNode == null || pNode == null || y2p == null) {
            return List.of();
        }

        String cypher;
        if (hNode != null && p2h != null) {
            cypher = """
                MATCH (y:`%s` {`%s`: $syndrome})-[:`%s`]->(p:`%s`)
                OPTIONAL MATCH (p)-[:`%s`]->(h:`%s`)
                WITH y, p, collect(DISTINCT h.`%s`) AS herbs
                RETURN p.`%s` AS name, herbs, y.`%s` AS syndrome
                ORDER BY name
                LIMIT %d
                """.formatted(
                    yNode.getLabel(), yNode.getNameProperty(),
                    y2p.getType(),
                    pNode.getLabel(),
                    p2h != null ? p2h.getType() : "",
                    hNode != null ? hNode.getLabel() : "",
                    hNode != null ? hNode.getNameProperty() : "",
                    pNode.getNameProperty(),
                    yNode.getNameProperty(),
                    limit
            );
        } else {
            cypher = """
                MATCH (y:`%s` {`%s`: $syndrome})-[:`%s`]->(p:`%s`)
                RETURN p.`%s` AS name, y.`%s` AS syndrome
                ORDER BY name
                LIMIT %d
                """.formatted(
                    yNode.getLabel(), yNode.getNameProperty(),
                    y2p.getType(),
                    pNode.getLabel(),
                    pNode.getNameProperty(),
                    yNode.getNameProperty(),
                    limit
            );
        }

        List<PrescriptionDetail> out = new ArrayList<>();
        try {
            try (var session = driver.session(SessionConfig.defaultConfig())) {
                session.executeRead(tx -> {
                    Result r = tx.run(cypher, Values.parameters("syndrome", syndrome));
                    while (r.hasNext()) {
                        Record record = r.next();
                        String name = record.get("name").asString("");
                        List<String> herbs = record.get("herbs").isNull() ? List.of() :
                                record.get("herbs").asList(Value::asString);
                        String synd = record.get("syndrome").asString(syndrome);
                        out.add(new PrescriptionDetail(name, herbs, "", synd, 1.0));
                    }
                    return null;
                });
            }
        } catch (Exception e) {
            log.warn("Neo4j query failed for prescriptionDetailsForSyndrome({}): {}", syndrome, e.getMessage());
            return List.of();
        }

        writeCache(cacheKey, out);
        return out;
    }
}
