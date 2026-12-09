package com.liugh.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

/**
 * The thread pool of the @Scheduled tasks (docs/Portal止损改造说明.md 第 4 项). Without it Spring Boot 1.5 runs them all
 * on one thread: one slow task (the hourly delete of cdr) held back every other. A task still never overlaps itself
 * (the next run of a cron task is planned when the current one ends). scheduler.pool-size, default 5.
 */
@Configuration
public class SchedulerConfig implements SchedulingConfigurer {
    private static final Logger logger = LoggerFactory.getLogger(SchedulerConfig.class);

    @Value("${scheduler.pool-size:5}")
    private int poolSize;

    @Bean(name = "portalTaskScheduler", destroyMethod = "shutdown")
    public ThreadPoolTaskScheduler portalTaskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(Math.max(1, poolSize));
        scheduler.setThreadNamePrefix("portal-scheduler-");
        // a task that throws is logged and runs again at its next time, as before
        scheduler.setErrorHandler(t -> logger.error("scheduled task failed", t));
        scheduler.setWaitForTasksToCompleteOnShutdown(false);
        scheduler.initialize();
        return scheduler;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        registrar.setTaskScheduler(portalTaskScheduler());
    }
}
