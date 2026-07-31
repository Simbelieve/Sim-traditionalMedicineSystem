package com.medicinesystem.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.cache")
public class AppCacheProperties {
    /**
     * Neo4j graph query cache TTL (seconds)
     */
    private long neo4jTtlSeconds = 300;

    public long getNeo4jTtlSeconds() {
        return neo4jTtlSeconds;
    }

    public void setNeo4jTtlSeconds(long neo4jTtlSeconds) {
        this.neo4jTtlSeconds = neo4jTtlSeconds;
    }
}
