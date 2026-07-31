package com.medicinesystem.config;

import com.medicinesystem.graph.GraphImportService;
import org.neo4j.driver.Driver;
import org.neo4j.driver.SessionConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

@Component
public class Neo4jIndexInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(Neo4jIndexInitializer.class);
    private final Driver driver;
    private final GraphImportService graphImportService;

    public Neo4jIndexInitializer(Driver driver, GraphImportService graphImportService) {
        this.driver = driver;
        this.graphImportService = graphImportService;
    }

    @Override
    public void run(String... args) {
        try (var session = driver.session(SessionConfig.defaultConfig())) {
            // 1. 创建约束与索引
            String[][] constraints = {
                {"Symptom", "name"},
                {"Syndrome", "name"},
                {"Prescription", "name"},
                {"Herb", "name"}
            };
            for (String[] c : constraints) {
                String label = c[0];
                String prop = c[1];
                String cypher = String.format(
                    "CREATE CONSTRAINT unique_%s_%s IF NOT EXISTS FOR (x:`%s`) REQUIRE x.`%s` IS UNIQUE",
                    label.toLowerCase(), prop.toLowerCase(), label, prop
                );
                session.executeWrite(tx -> {
                    tx.run(cypher).consume();
                    return null;
                });
                log.info("Neo4j constraint/index ensured: {} ({})", label, prop);
            }

            // 2. 检查是否有数据，若为空则自动导入四元组
            boolean hasData = session.executeRead(tx -> {
                var result = tx.run("MATCH (n:Symptom) RETURN count(n) AS cnt LIMIT 1");
                return result.hasNext() && result.next().get("cnt").asLong(0) > 0;
            });

            if (!hasData) {
                log.info("Neo4j graph is empty, starting auto-import of quadruples...");
                try {
                    GraphImportService.ImportStats stats = graphImportService.importConfiguredQuadruplesFile();
                    log.info("Neo4j auto-import completed: {} rows in {} batches ({}ms)",
                            stats.rowsParsed(), stats.batches(), stats.durationMs());
                } catch (Exception e) {
                    log.warn("Neo4j auto-import failed: {}", e.getMessage());
                }
            } else {
                log.info("Neo4j graph already has data, skipping import");
            }

        } catch (Exception e) {
            log.warn("Neo4j initialization skipped (Neo4j may not be running): {}", e.getMessage());
        }
    }
}
