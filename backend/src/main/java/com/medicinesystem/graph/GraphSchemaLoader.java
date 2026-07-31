package com.medicinesystem.graph;

import com.medicinesystem.config.AppGraphProperties;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.Constructor;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

@Component
public class GraphSchemaLoader {
    private final AppGraphProperties props;
    private volatile GraphSchema cached;

    public GraphSchemaLoader(AppGraphProperties props) {
        this.props = props;
    }

    public GraphSchema load() {
        GraphSchema c = cached;
        if (c != null) {
            return c;
        }
        synchronized (this) {
            if (cached != null) {
                return cached;
            }
            String schemaFile = props.getSchemaFile();
            if (schemaFile == null || schemaFile.isBlank()) {
                throw new IllegalStateException("app.graph.schemaFile is empty");
            }

            Yaml yaml = new Yaml(new Constructor(GraphSchema.class, new LoaderOptions()));
            try (InputStream in = open(schemaFile)) {
                GraphSchema loaded = yaml.load(in);
                if (loaded == null || loaded.getNodes() == null || loaded.getRelationships() == null) {
                    throw new IllegalStateException("Invalid graph schema yaml");
                }
                cached = loaded;
                return cached;
            } catch (Exception e) {
                throw new IllegalStateException("Failed to load graph schema yaml: " + schemaFile, e);
            }
        }
    }

    private InputStream open(String schemaFile) throws Exception {
        if (schemaFile.startsWith("classpath:")) {
            String p = schemaFile.substring("classpath:".length());
            ClassPathResource res = new ClassPathResource(p);
            return new BufferedInputStream(res.getInputStream());
        }
        return new BufferedInputStream(Files.newInputStream(Path.of(schemaFile)));
    }
}
