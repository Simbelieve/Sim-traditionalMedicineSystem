package com.medicinesystem.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 线程池配置 — 支撑 ≥100 并发场景下的异步任务执行。
 * 提供两个独立线程池：
 * 1. medAsyncExecutor  — 通用异步任务（日志、事件记录）
 * 2. aiTaskExecutor     — AI 推理耗时任务（NER、分类、推荐、对话生成）
 */
@Configuration
@EnableAsync
public class ThreadPoolConfig {

    private static final Logger log = LoggerFactory.getLogger(ThreadPoolConfig.class);

    /**
     * 通用异步线程池（日志、事件、通知等轻量任务）。
     * 用于标注 {@code @Async("medAsyncExecutor")} 的方法。
     */
    @Bean("medAsyncExecutor")
    public ThreadPoolTaskExecutor medAsyncExecutor() {
        return buildExecutor(
                "med-async-",
                8,    // corePoolSize
                16,   // maxPoolSize
                200,  // queueCapacity
                new ThreadPoolExecutor.CallerRunsPolicy()
        );
    }

    /**
     * AI 推理专用线程池（NER、证候分类、T5-RAG、推荐计算等 CPU 密集型任务）。
     * 较小的核心线程数避免过多并发 Python 子进程占满系统资源。
     * 用于标注 {@code @Async("aiTaskExecutor")} 的方法。
     */
    @Bean("aiTaskExecutor")
    public ThreadPoolTaskExecutor aiTaskExecutor() {
        return buildExecutor(
                "ai-infer-",
                4,    // corePoolSize — Python 进程数限制
                8,    // maxPoolSize
                50,   // queueCapacity — AI 任务队列不宜过大
                new ThreadPoolExecutor.CallerRunsPolicy()
        );
    }

    /**
     * 覆盖 Spring Boot 默认的 TaskExecutor，使未指定名称的 {@code @Async}
     * 方法使用通用线程池。
     */
    @Bean
    public ThreadPoolTaskExecutor taskExecutor() {
        return medAsyncExecutor();
    }

    private static ThreadPoolTaskExecutor buildExecutor(
            String prefix,
            int corePoolSize,
            int maxPoolSize,
            int queueCapacity,
            RejectedExecutionHandler rejectedHandler
    ) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(corePoolSize);
        executor.setMaxPoolSize(maxPoolSize);
        executor.setQueueCapacity(queueCapacity);
        executor.setKeepAliveSeconds(60);
        executor.setThreadNamePrefix(prefix);
        executor.setRejectedExecutionHandler(rejectedHandler);
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        log.info("ThreadPool '{}' initialized: core={}, max={}, queue={}",
                prefix, corePoolSize, maxPoolSize, queueCapacity);
        return executor;
    }
}
