package com.medicinesystem.graph;

import java.util.Map;

public class GraphSchema {
    public static class NodeSpec {
        private String label;
        private String nameProperty;

        public String getLabel() {
            return label;
        }

        public void setLabel(String label) {
            this.label = label;
        }

        public String getNameProperty() {
            return nameProperty;
        }

        public void setNameProperty(String nameProperty) {
            this.nameProperty = nameProperty;
        }
    }

    public static class RelSpec {
        private String type;
        private String from;
        private String to;

        public String getType() {
            return type;
        }

        public void setType(String type) {
            this.type = type;
        }

        public String getFrom() {
            return from;
        }

        public void setFrom(String from) {
            this.from = from;
        }

        public String getTo() {
            return to;
        }

        public void setTo(String to) {
            this.to = to;
        }
    }

    private Map<String, NodeSpec> nodes;
    private Map<String, RelSpec> relationships;

    public Map<String, NodeSpec> getNodes() {
        return nodes;
    }

    public void setNodes(Map<String, NodeSpec> nodes) {
        this.nodes = nodes;
    }

    public Map<String, RelSpec> getRelationships() {
        return relationships;
    }

    public void setRelationships(Map<String, RelSpec> relationships) {
        this.relationships = relationships;
    }
}
