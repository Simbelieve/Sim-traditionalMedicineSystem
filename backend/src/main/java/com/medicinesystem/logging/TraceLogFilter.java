package com.medicinesystem.logging;

import com.medicinesystem.privacy.Desensitizer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Map;
import java.util.UUID;

/**
 * 全链路日志：为每个请求生成 traceId 并记录关键字段（对敏感字段做脱敏）。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceLogFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(TraceLogFilter.class);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String traceId = UUID.randomUUID().toString();
        MDC.put("traceId", traceId);
        response.setHeader("X-Trace-Id", traceId);

        long start = System.currentTimeMillis();
        try {
            Map<String, String> headers = extractHeaders(request);
            filterChain.doFilter(request, response);
            long costMs = System.currentTimeMillis() - start;
            log.info("traceId={} {} {} status={} costMs={} headers={}",
                    traceId,
                    request.getMethod(),
                    request.getRequestURI(),
                    response.getStatus(),
                    costMs,
                    headers);
        } catch (Exception e) {
            long costMs = System.currentTimeMillis() - start;
            log.error("traceId={} {} {} failed costMs={}", traceId, request.getMethod(), request.getRequestURI(), costMs, e);
            throw e;
        } finally {
            MDC.remove("traceId");
        }
    }

    private Map<String, String> extractHeaders(HttpServletRequest request) {
        try {
            Enumeration<String> names = request.getHeaderNames();
            if (names == null) {
                return Collections.emptyMap();
            }
            java.util.HashMap<String, String> out = new java.util.HashMap<>();
            while (names.hasMoreElements()) {
                String name = names.nextElement();
                String value = request.getHeader(name);
                if (value == null) {
                    continue;
                }
                // 仅脱敏常见敏感信息；Authorization 直接丢弃
                if ("Authorization".equalsIgnoreCase(name)) {
                    continue;
                }
                out.put(name, Desensitizer.desensitize(value));
            }
            return out;
        } catch (Exception ignored) {
            return Collections.emptyMap();
        }
    }
}

