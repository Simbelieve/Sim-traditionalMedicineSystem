package com.medicinesystem.graph;

import com.medicinesystem.config.AppGraphProperties;
import jakarta.annotation.PostConstruct;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Result;
import org.neo4j.driver.SessionConfig;
import org.neo4j.driver.Values;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class GraphImportService {

    private static final Logger log = LoggerFactory.getLogger(GraphImportService.class);

    private final Driver driver;
    private final GraphSchemaLoader schemaLoader;
    private final AppGraphProperties props;

    public GraphImportService(Driver driver, GraphSchemaLoader schemaLoader, AppGraphProperties props) {
        this.driver = driver;
        this.schemaLoader = schemaLoader;
        this.props = props;
    }

    /**
     * 启动时自动检测图谱是否为空，若为空则自动导入四元组数据。
     */
    @PostConstruct
    public void autoImportIfEmpty() {
        try {
            GraphSchema schema = schemaLoader.load();
            var symptomNode = schema.getNodes().get("Symptom");
            if (symptomNode == null) return;
            long count;
            try (var session = driver.session(SessionConfig.defaultConfig())) {
                count = session.executeRead(tx -> {
                    Result r = tx.run("MATCH (s:" + symptomNode.getLabel() + ") RETURN count(s) AS cnt");
                    if (r.hasNext()) return r.next().get("cnt").asLong(0L);
                    return 0L;
                });
            }
            if (count == 0) {
                log.info("Neo4j graph is empty, auto-importing quadruples data...");
                ImportStats stats = importConfiguredQuadruplesFile();
                log.info("Auto-import completed: {} rows in {} batches, {}ms",
                        stats.rowsParsed(), stats.batches(), stats.durationMs());
            } else {
                log.info("Neo4j graph already has {} Symptom nodes, skipping auto-import", count);
            }
        } catch (Exception e) {
            log.warn("Auto-import check/import failed (non-fatal, graph may need manual import): {}", e.getMessage());
        }
    }

    public record ImportStats(int rowsParsed, int batches, long durationMs) {
    }

    public ImportStats importConfiguredQuadruplesFile() {
        String p = props.getQuadruplesFile();
        if (p == null || p.isBlank()) {
            throw new IllegalArgumentException("app.graph.quadruplesFile is empty");
        }
        return importQuadruples(Path.of(p));
    }

    public ImportStats importQuadruples(Path path) {
        long t0 = System.currentTimeMillis();
        if (!Files.exists(path)) {
            throw new IllegalArgumentException("quadruples file not found: " + path.toAbsolutePath());
        }

        GraphSchema schema = schemaLoader.load();
        GraphSchema.RelSpec s2y = schema.getRelationships().get("symptomToSyndrome");
        GraphSchema.RelSpec y2p = schema.getRelationships().get("syndromeToPrescription");
        GraphSchema.RelSpec p2h = schema.getRelationships().get("prescriptionToHerb");
        if (s2y == null || y2p == null || p2h == null) {
            throw new IllegalStateException("graph-schema.yml missing required relationship keys");
        }

        GraphSchema.NodeSpec symptomNode = schema.getNodes().get(s2y.getFrom());
        GraphSchema.NodeSpec syndromeNode = schema.getNodes().get(s2y.getTo());
        GraphSchema.NodeSpec prescriptionNode = schema.getNodes().get(y2p.getTo());
        GraphSchema.NodeSpec herbNode = schema.getNodes().get(p2h.getTo());
        if (symptomNode == null || syndromeNode == null || prescriptionNode == null || herbNode == null) {
            throw new IllegalStateException("graph-schema.yml missing required node keys for relationships");
        }

        List<String> lines;
        try {
            lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("failed to read quadruples file", e);
        }
        if (lines.isEmpty()) {
            return new ImportStats(0, 0, System.currentTimeMillis() - t0);
        }

        String headerLine = lines.get(0);
        // Strip UTF-8 BOM if present
        if (!headerLine.isEmpty() && headerLine.charAt(0) == '\uFEFF') {
            headerLine = headerLine.substring(1);
        }
        Map<String, Integer> col = parseHeader(headerLine);

        Integer cSymptom = col.get("symptom");
        Integer cSyndrome = col.get("syndrome");
        Integer cPrescription = col.get("prescription");
        Integer cHerb = col.get("herb");
        if (cSymptom == null || cSyndrome == null || cPrescription == null || cHerb == null) {
            throw new IllegalArgumentException(
                    "CSV header must contain columns: symptom,syndrome,prescription,herb (case-insensitive). Got: " + headerLine
            );
        }

        ensureUniquenessConstraints(schema);

        List<Map<String, Object>> batch = new ArrayList<>();
        int rows = 0;
        int batches = 0;
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line == null || line.isBlank()) {
                continue;
            }
            List<String> parts = splitCsvLine(line);
            if (parts.size() != col.size()) {
                // tolerate jagged lines by skipping
                continue;
            }
            String symptom = parts.get(cSymptom).trim();
            String syndrome = parts.get(cSyndrome).trim();
            String prescription = parts.get(cPrescription).trim();
            String herb = parts.get(cHerb).trim();
            if (symptom.isEmpty() || syndrome.isEmpty() || prescription.isEmpty() || herb.isEmpty()) {
                continue;
            }

            Map<String, Object> row = new HashMap<>();
            row.put("symptom", symptom);
            row.put("syndrome", syndrome);
            row.put("prescription", prescription);
            row.put("herb", herb);
            batch.add(row);
            rows++;

            if (batch.size() >= 500) {
                writeBatch(symptomNode, syndromeNode, prescriptionNode, herbNode, s2y, y2p, p2h, batch);
                batches++;
                batch.clear();
            }
        }
        if (!batch.isEmpty()) {
            writeBatch(symptomNode, syndromeNode, prescriptionNode, herbNode, s2y, y2p, p2h, batch);
            batches++;
        }

        return new ImportStats(rows, batches, System.currentTimeMillis() - t0);
    }

    private void ensureUniquenessConstraints(GraphSchema schema) {
        try (var session = driver.session(SessionConfig.defaultConfig())) {
            session.executeWrite(tx -> {
                for (GraphSchema.NodeSpec n : schema.getNodes().values()) {
                    String label = n.getLabel();
                    String prop = n.getNameProperty();
                    String cypher = """
                            CREATE CONSTRAINT unique_%s_%s IF NOT EXISTS
                            FOR (x:`%s`)
                            REQUIRE x.`%s` IS UNIQUE
                            """.formatted(safeIdent(label), safeIdent(prop), label.replace("`", ""), prop.replace("`", ""));
                    Result r = tx.run(cypher);
                    r.consume();
                }
                return null;
            });
        }
    }

    private void writeBatch(
            GraphSchema.NodeSpec symptomNode,
            GraphSchema.NodeSpec syndromeNode,
            GraphSchema.NodeSpec prescriptionNode,
            GraphSchema.NodeSpec herbNode,
            GraphSchema.RelSpec s2y,
            GraphSchema.RelSpec y2p,
            GraphSchema.RelSpec p2h,
            List<Map<String, Object>> batch
    ) {
        String cypher = """
                UNWIND $batch AS row
                MERGE (s:`%s` {`%s`: row.symptom})
                MERGE (y:`%s` {`%s`: row.syndrome})
                MERGE (p:`%s` {`%s`: row.prescription})
                MERGE (h:`%s` {`%s`: row.herb})
                MERGE (s)-[:`%s`]->(y)
                MERGE (y)-[:`%s`]->(p)
                MERGE (p)-[:`%s`]->(h)
                """.formatted(
                symptomNode.getLabel(), symptomNode.getNameProperty(),
                syndromeNode.getLabel(), syndromeNode.getNameProperty(),
                prescriptionNode.getLabel(), prescriptionNode.getNameProperty(),
                herbNode.getLabel(), herbNode.getNameProperty(),
                s2y.getType(),
                y2p.getType(),
                p2h.getType()
        );

        try (var session = driver.session(SessionConfig.defaultConfig())) {
            session.executeWrite(tx -> {
                Result r = tx.run(cypher, Values.parameters("batch", batch));
                r.consume();
                return null;
            });
        }
    }

    private static String safeIdent(String s) {
        return s.replaceAll("[^a-zA-Z0-9_]+", "_");
    }

    private static Map<String, Integer> parseHeader(String headerLine) {
        List<String> cols = splitCsvLine(headerLine);
        Map<String, Integer> m = new HashMap<>();
        for (int i = 0; i < cols.size(); i++) {
            String key = cols.get(i).trim().toLowerCase(Locale.ROOT);
            m.put(key, i);
        }
        return m;
    }

    /**
     * Minimal CSV splitter: supports normal commas, does not fully implement quotes escaping beyond basic cases.
     */
    private static List<String> splitCsvLine(String line) {
        // keep it simple: split on comma for graduation demo datasets
        String[] parts = line.split(",", -1);
        List<String> out = new ArrayList<>(parts.length);
        for (String p : parts) {
            out.add(p);
        }
        return out;
    }
}
