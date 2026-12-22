package com.materialstudio.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

@Configuration
public class AsyncConfig {

    @Bean("taskExecutor")
    public ThreadPoolTaskExecutor taskExecutor(AppProperties props) {
        var e = new ThreadPoolTaskExecutor();
        e.setCorePoolSize(props.task().poolSize());
        e.setMaxPoolSize(props.task().poolSize());
        e.setQueueCapacity(props.task().queueCapacity());
        e.setThreadNamePrefix("task-worker-");
        e.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        e.setWaitForTasksToCompleteOnShutdown(true);
        e.setAwaitTerminationSeconds(10);
        e.initialize();
        return e;
    }
}
