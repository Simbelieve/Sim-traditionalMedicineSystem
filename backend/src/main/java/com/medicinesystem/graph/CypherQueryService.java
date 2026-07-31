package com.medicinesystem.graph;

import org.neo4j.driver.Driver;
import org.neo4j.driver.Record;
import org.neo4j.driver.Result;
import org.neo4j.driver.SessionConfig;
import org.neo4j.driver.Value;
import org.neo4j.driver.Values;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

@Service
public class CypherQueryService {

    private final Driver driver;

    private static final Pattern FORBIDDEN = Pattern.compile(
            "(?is)\\b(create|merge|delete|detach\\s+delete|set|remove|drop|call\\s+dbms|admin)\\b"
    );

    public CypherQueryService(Driver driver) {
        this.driver = driver;
    }

    public record CypherReadRequest(String cypher, Map<String, Object> parameters) {
    }

    public List<Map<String, Object>> readOnly(CypherReadRequest req) {
        if (req == null || req.cypher() == null || req.cypher().isBlank()) {
            throw new IllegalArgumentException("cypher is empty");
        }
        assertReadOnly(req.cypher());

        Map<String, Object> params = req.parameters() == null ? Map.of() : req.parameters();
        try (var session = driver.session(SessionConfig.defaultConfig())) {
            return session.executeRead(tx -> {
                Result r = tx.run(req.cypher(), Values.value(params));
                List<Map<String, Object>> rows = new ArrayList<>();
                while (r.hasNext()) {
                    Record rec = r.next();
                    Map<String, Object> m = new LinkedHashMap<>();
                    for (String k : rec.keys()) {
                        Value v = rec.get(k);
                        m.put(k, v.isNull() ? null : v.asObject());
                    }
                    rows.add(m);
                }
                return rows;
            });
        }
    }

    private void assertReadOnly(String cypher) {
        String normalized = stripLineComments(cypher).trim().toLowerCase(Locale.ROOT);
        if (FORBIDDEN.matcher(normalized).find()) {
            throw new IllegalArgumentException("Only read-only Cypher is allowed");
        }
        // Basic guard: must start with common read prefixes
        if (!(normalized.startsWith("match")
                || normalized.startsWith("optional match")
                || normalized.startsWith("with")
                || normalized.startsWith("unwind")
                || normalized.startsWith("call")
                || normalized.startsWith("return")
                || normalized.startsWith("show"))) {
            throw new IllegalArgumentException("Cypher must begin with a read-like clause");
        }
    }

    private String stripLineComments(String input) {
        String[] lines = input.split("\\R");
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            String t = line.trim();
            if (t.startsWith("//")) {
                continue;
            }
            sb.append(line).append('\n');
        }
        return sb.toString();
    }
}
