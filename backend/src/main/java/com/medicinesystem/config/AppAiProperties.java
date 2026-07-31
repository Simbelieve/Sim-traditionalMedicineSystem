package com.medicinesystem.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.ai")
public class AppAiProperties {
    private String pythonExecutable;
    private String workDir;
    private String serviceBaseUrl;
    private String nerInferScript;
    private String nerModelDir;
    private String t5InferScript;
    private String t5ModelDir;
    private String recInferScript;
    private String recModelDir;
    private String syndromeInferScript;
    private String syndromeModelDir;
    private String ocrInferScript;

    public String getPythonExecutable() { return pythonExecutable; }
    public void setPythonExecutable(String v) { this.pythonExecutable = v; }
    public String getWorkDir() { return workDir; }
    public void setWorkDir(String v) { this.workDir = v; }
    public String getServiceBaseUrl() { return serviceBaseUrl; }
    public void setServiceBaseUrl(String v) { this.serviceBaseUrl = v; }
    public String getNerInferScript() { return nerInferScript; }
    public void setNerInferScript(String v) { this.nerInferScript = v; }
    public String getNerModelDir() { return nerModelDir; }
    public void setNerModelDir(String v) { this.nerModelDir = v; }
    public String getT5InferScript() { return t5InferScript; }
    public void setT5InferScript(String v) { this.t5InferScript = v; }
    public String getT5ModelDir() { return t5ModelDir; }
    public void setT5ModelDir(String v) { this.t5ModelDir = v; }
    public String getRecInferScript() { return recInferScript; }
    public void setRecInferScript(String v) { this.recInferScript = v; }
    public String getRecModelDir() { return recModelDir; }
    public void setRecModelDir(String v) { this.recModelDir = v; }
    public String getSyndromeInferScript() { return syndromeInferScript; }
    public void setSyndromeInferScript(String v) { this.syndromeInferScript = v; }
    public String getSyndromeModelDir() { return syndromeModelDir; }
    public void setSyndromeModelDir(String v) { this.syndromeModelDir = v; }
    public String getOcrInferScript() { return ocrInferScript; }
    public void setOcrInferScript(String v) { this.ocrInferScript = v; }

    /** 根据脚本文件名映射到 FastAPI 端点路径 */
    public static String scriptToEndpoint(String scriptFileName) {
        java.util.Map<String, String> map = java.util.Map.of(
            "infer_ner_bert_crf.py", "/ner/extract",
            "infer_syndrome.py", "/syndrome/classify",
            "infer_t5_rag.py", "/rag/turn",
            "infer_recommendation.py", "/recommend",
            "infer_ocr_prescription.py", "/ocr/recognize"
        );
        return map.getOrDefault(scriptFileName, null);
    }
}
