package com.oacloud.process.task;

import com.oacloud.process.service.ProcessService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 审批超时定时扫描：
 * 按节点配置的 timeout_hours / timeout_action 自动通过、自动驳回或转上级处理，
 * 让「审批链配置」里的超时策略真正生效。
 *
 * 扫描间隔默认 5 分钟，可通过 process.timeout-scan-delay 调整（毫秒）。
 * 每条任务单独走一次事务，单条失败不影响其余任务。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProcessTimeoutTask {

    /** 流程服务：找超时任务、按节点策略处理超时任务都在它里面 */
    private final ProcessService processService;

    /**
     * 定时入口：先让服务扫出所有"已过 timeout_at 且仍待审"的任务ID，再逐条处理。
     *
     * <p>{@code fixedDelayString} 表示"上一次跑完后再等这么久跑下一次"（不是固定频率），
     * 配置项 {@code process.timeout-scan-delay} 不存在时用冒号后的默认值 300000 毫秒（5 分钟）。
     * 用 fixedDelay 而不是 fixedRate，是为了避免上一轮还没处理完就又开一轮。</p>
     */
    @Scheduled(fixedDelayString = "${process.timeout-scan-delay:300000}")
    public void scanTimeout() {
        try {
            // 只取ID列表，避免一次把整个实体加载进内存
            List<Long> taskIds = processService.findTimeoutTaskIds(); // 扫描条件：timeout_at 已过且仍为 PENDING 的任务
            if (taskIds.isEmpty()) return; // 本轮没有超时任务，直接结束
            int handled = 0; // 统计真正执行了动作（通过/驳回/转上级）的条数
            for (Long taskId : taskIds) { // 逐条处理，互不影响
                try {
                    // 返回 true 表示这次真的执行了动作（自动通过/驳回/转上级），false 表示条件已不满足被跳过
                    if (processService.handleTimeoutTask(taskId)) handled++;
                } catch (Exception e) {
                    // 单条失败不影响其余任务，避免一条脏数据拖垮整个扫描
                    log.error("超时任务处理失败 taskId={}", taskId, e);
                }
            }
            log.info("审批超时扫描完成：命中 {} 条，处理 {} 条", taskIds.size(), handled);
        } catch (Exception exception) {
            // 最外层兜底：查ID就失败（如数据库连接问题）时只记日志，不能把定时线程打挂
            log.error("审批超时扫描失败", exception);
        }
    }
}
