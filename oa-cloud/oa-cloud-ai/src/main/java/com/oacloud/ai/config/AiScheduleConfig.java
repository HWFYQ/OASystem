package com.oacloud.ai.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/** 准备 AI 后台用的线程池，并开启定时任务。 */
@Configuration
@EnableScheduling
public class AiScheduleConfig {
    /** 智能体执行用的线程池。容器关闭时会调用 shutdown 停掉线程。 */
    @Bean(destroyMethod = "shutdown")
    public java.util.concurrent.ExecutorService aiExecutionExecutor() { // 返回值是 JDK 自带的线程池接口，调用方只关心「提交任务」
        // ThreadPoolExecutor 圆括号里按顺序是：核心线程数、最大线程数、空闲存活时间、时间单位、等待队列、创建线程的方法
        return new java.util.concurrent.ThreadPoolExecutor(2, 2, 0, java.util.concurrent.TimeUnit.SECONDS,
                // 队列最多排 16 个还没开始的任务
                new java.util.concurrent.ArrayBlockingQueue<>(16), runnable -> {
                    // new Thread 的两个参数：要执行的任务，以及线程名字
                    var thread = new Thread(runnable, "ai-assistant-execution");
                    // 设成守护线程，主程序退出时不必等它跑完
                    thread.setDaemon(true);
                    return thread; // 返回创建好的线程给线程池使用
                });
    }

    /** 定时任务用的线程池，同时只跑 2 个任务。 */
    @Bean
    public ThreadPoolTaskExecutor aiScheduleExecutor() { // 返回 Spring 封装的线程池，交给 @Scheduled 任务使用
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor(); // 先建空线程池，下面逐项设置参数
        // 平时保持 2 个线程，最多也是 2 个
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2); // 最大线程数与核心数一致，避免任务多时临时扩线程
        // 队列容量为 0，多出来的任务不排队，直接由调用方处理
        executor.setQueueCapacity(0);
        // 线程名字都以这个前缀开头，方便在日志里辨认
        executor.setThreadNamePrefix("ai-scheduled-");
        // 服务关闭时先等正在跑的任务结束，最多等 30 秒
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30); // 等待上限 30 秒，超时就不再等
        return executor; // 返回给 Spring 管理，作为定时任务的执行器
    }
}
