package com.medicinesystem.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.graph")
public class AppGraphProperties {
    private String quadruplesFile;
    private String dialogsFile;
    private String schemaFile;

    public String getQuadruplesFile() {
        return quadruplesFile;
    }

    public void setQuadruplesFile(String quadruplesFile) {
        this.quadruplesFile = quadruplesFile;
    }

    public String getDialogsFile() {
        return dialogsFile;
    }

    public void setDialogsFile(String dialogsFile) {
        this.dialogsFile = dialogsFile;
    }

    public String getSchemaFile() {
        return schemaFile;
    }

    public void setSchemaFile(String schemaFile) {
        this.schemaFile = schemaFile;
    }
}
