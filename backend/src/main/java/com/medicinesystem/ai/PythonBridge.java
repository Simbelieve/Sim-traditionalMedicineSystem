package com.medicinesystem.ai;

import com.medicinesystem.config.AppAiProperties;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.springframework.http.client.SimpleClientHttpRequestFactory;

@Component
public class PythonBridge {

    private static final Logger log = LoggerFactory.getLogger(PythonBridge.class);
    private final AppAiProperties props;
    private final RestTemplate restTemplate;
    private Process aiServerProcess;

    public PythonBridge(AppAiProperties props) {
        this.props = props;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) Duration.ofSeconds(10).toMillis());
        factory.setReadTimeout((int) Duration.ofSeconds(600).toMillis());
        this.restTemplate = new RestTemplate(factory);
    }

    public record RunResult(int exitCode, String stdout, String stderr) {}

    @PostConstruct
    public void ensureAiServerRunning() {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (aiServerProcess != null && aiServerProcess.isAlive()) {
                aiServerProcess.destroyForcibly();
                log.info("AI server process stopped");
            }
        }));
        String baseUrl = props.getServiceBaseUrl();
        if (baseUrl == null || baseUrl.isBlank()) {
            log.info("AI service base URL not configured, using subprocess mode");
            return;
        }
        String healthUrl = baseUrl.replaceAll("/+$", "") + "/health";
        try {
            ResponseEntity<String> resp = restTemplate.getForEntity(healthUrl, String.class);
            if (resp.getStatusCode().is2xxSuccessful()) {
                log.info("AI server already running at {}", baseUrl);
                return;
            }
        } catch (Exception ignored) {}

        log.info("AI server not reachable at {}, auto-starting...", baseUrl);
        startAiServer(baseUrl);
    }

    private void startAiServer(String baseUrl) {
        Path workDir = Path.of(props.getWorkDir()).toAbsolutePath().normalize();
        Path script = workDir.resolve("serve_api.py").normalize();
        if (!script.toFile().exists()) {
            log.warn("serve_api.py not found at {}, subprocess mode will be used for each call", script);
            return;
        }

        int port = 8000;
        try {
            java.net.URL url = new java.net.URL(baseUrl);
            port = url.getPort() > 0 ? url.getPort() : 8000;
        } catch (Exception ignored) {}

        List<String> cmd = List.of(
                props.getPythonExecutable(),
                script.toString(),
                "--port", String.valueOf(port),
                "--host", "127.0.0.1"
        );

        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.directory(workDir.toFile());
            pb.redirectErrorStream(true);
            aiServerProcess = pb.start();

            String healthUrl = baseUrl.replaceAll("/+$", "") + "/health";
            long deadline = System.currentTimeMillis() + 120000;
            while (System.currentTimeMillis() < deadline) {
                try { Thread.sleep(2000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
                try {
                    ResponseEntity<String> resp = restTemplate.getForEntity(healthUrl, String.class);
                    if (resp.getStatusCode().is2xxSuccessful()) {
                        log.info("AI server started successfully at {}", baseUrl);
                        return;
                    }
                } catch (Exception ignored) {}
            }
            log.warn("AI server did not become healthy within 120s, proceeding anyway");
        } catch (Exception e) {
            log.warn("Failed to start AI server: {}", e.getMessage());
        }
    }

    public RunResult run(String scriptFileName, List<String> args, String stdin, long timeoutSeconds) {
        String baseUrl = props.getServiceBaseUrl();
        if (baseUrl != null && !baseUrl.isBlank()) {
            return runHttp(baseUrl, scriptFileName, stdin);
        }
        return runSubprocess(scriptFileName, args, stdin, timeoutSeconds);
    }

    private RunResult runHttp(String baseUrl, String scriptFileName, String stdin) {
        String endpoint = AppAiProperties.scriptToEndpoint(scriptFileName);
        if (endpoint == null) {
            return new RunResult(-1, "", "Unknown script: " + scriptFileName);
        }
        String url = baseUrl.replaceAll("/+$", "") + endpoint;
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            HttpEntity<String> entity = new HttpEntity<>(stdin, headers);
            ResponseEntity<String> resp = restTemplate.postForEntity(url, entity, String.class);
            if (resp.getStatusCode().is2xxSuccessful()) {
                String body = resp.getBody();
                return new RunResult(0, body != null ? body : "", "");
            }
            return new RunResult(-1, "", "HTTP " + resp.getStatusCode());
        } catch (Exception e) {
            return new RunResult(-1, "", "HTTP call failed: " + e.getMessage());
        }
    }

    private RunResult runSubprocess(String scriptFileName, List<String> args, String stdin, long timeoutSeconds) {
        Path workDir = Path.of(props.getWorkDir()).toAbsolutePath().normalize();
        Path script = workDir.resolve(scriptFileName).normalize();
        if (!script.startsWith(workDir)) {
            throw new IllegalArgumentException("Invalid script path");
        }

        List<String> cmd = new ArrayList<>();
        cmd.add(props.getPythonExecutable());
        cmd.add(script.toString());
        cmd.addAll(args == null ? List.of() : args);

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(workDir.toFile());
        pb.redirectErrorStream(false);

        try {
            Process p = pb.start();
            if (stdin != null) {
                p.getOutputStream().write(stdin.getBytes(StandardCharsets.UTF_8));
                p.getOutputStream().close();
            }

            boolean finished = p.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                p.destroyForcibly();
                return new RunResult(-1, "", "timeout");
            }

            ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
            p.getInputStream().transferTo(outBuf);
            ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
            p.getErrorStream().transferTo(errBuf);

            return new RunResult(
                    p.exitValue(),
                    outBuf.toString(StandardCharsets.UTF_8),
                    errBuf.toString(StandardCharsets.UTF_8)
            );
        } catch (Exception e) {
            return new RunResult(-1, "", "failed to run python: " + e.getMessage());
        }
    }
}
