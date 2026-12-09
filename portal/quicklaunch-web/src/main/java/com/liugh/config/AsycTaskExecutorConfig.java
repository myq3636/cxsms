package com.liugh.config;

import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * 线程池配置、启用异步
 *
 * 队列满时的处理按任务性质区分（docs/Portal止损改造说明.md 第 5、6、7 项）：
 * 发消息、邮件、操作日志不能丢，队列满了由调用方线程执行（并记 WARN）；
 * 文件短信的 CDR 状态刷新由定时任务反复触发，队列满了丢弃这一次（并记 WARN），不再占用请求线程或定时任务线程。
 *
 * @author liugh
 *
 */
//开启异步
@EnableAsync(proxyTargetClass = true)
@Configuration
public class AsycTaskExecutorConfig {

	private static final Logger logger = LoggerFactory.getLogger(AsycTaskExecutorConfig.class);
	/** 同一个线程池满了的 WARN 最多每分钟一条 */
	private static final long WARN_EVERY_MS = 60000;

	@Bean(name = "sendMsgExecutor")
	public Executor threadPoolTaskExecutor() {
		// 发消息不能丢：队列从 200 加到 2000，满了仍由调用方执行
		return pool("send-Msg-thread-", 30, 50, 2000, callerRuns("sendMsgExecutor"));
	}

	@Bean(name = "cdrStatusExecutor")
	public Executor cdrStatusTaskExecutor() {
		// CDR 状态刷新：满了丢弃这一次，下一轮定时任务会再刷新
		return pool("cdr-thread-", 20, 50, 200, discard("cdrStatusExecutor"));
	}

	/** MailServiceImpl 的 @Async("mailExecutor")：原来没有指定线程池，每封邮件新建一个线程 */
	@Bean(name = "mailExecutor")
	public Executor mailExecutor() {
		return pool("mail-thread-", 2, 4, 200, callerRuns("mailExecutor"));
	}

	/** RecordLogAspect 写 operation_log：原来在请求线程里同步写 */
	@Bean(name = "opLogExecutor")
	public Executor opLogExecutor() {
		return pool("oplog-thread-", 2, 4, 2000, callerRuns("opLogExecutor"));
	}

	private static Executor pool(String prefix, int core, int max, int queue, RejectedExecutionHandler rejected) {
		ThreadPoolTaskExecutor taskExecutor = new ThreadPoolTaskExecutor();
		taskExecutor.setCorePoolSize(core);
		taskExecutor.setMaxPoolSize(max);
		taskExecutor.setQueueCapacity(queue);
		taskExecutor.setKeepAliveSeconds(60);
		taskExecutor.setThreadNamePrefix(prefix);
		taskExecutor.setRejectedExecutionHandler(rejected);
		// 调度器shutdown被调用时等待当前被调度的任务完成
		taskExecutor.setWaitForTasksToCompleteOnShutdown(true);
		// 等待时长
		taskExecutor.setAwaitTerminationSeconds(20);
		taskExecutor.initialize();
		return taskExecutor;
	}

	/** 满了由调用方线程执行，并记 WARN */
	private static RejectedExecutionHandler callerRuns(final String name) {
		final ThreadPoolExecutor.CallerRunsPolicy run = new ThreadPoolExecutor.CallerRunsPolicy();
		final AtomicLong warnedAt = new AtomicLong();
		final AtomicLong times = new AtomicLong();
		return (r, executor) -> {
			warn(name, "full, the task runs in the calling thread", warnedAt, times);
			run.rejectedExecution(r, executor);
		};
	}

	/** 满了丢弃，并记 WARN */
	private static RejectedExecutionHandler discard(final String name) {
		final AtomicLong warnedAt = new AtomicLong();
		final AtomicLong times = new AtomicLong();
		return (r, executor) -> warn(name, "full, the task is dropped", warnedAt, times);
	}

	private static void warn(String name, String what, AtomicLong warnedAt, AtomicLong times) {
		long n = times.incrementAndGet();
		long now = System.currentTimeMillis();
		long last = warnedAt.get();
		if (now - last >= WARN_EVERY_MS && warnedAt.compareAndSet(last, now)) {
			times.set(0);
			logger.warn("thread pool {} {} ({} times since the last warning)", name, what, n);
		}
	}
}
