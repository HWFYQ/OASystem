package com.oacloud.process.scheduler;

// LambdaQueryWrapper：MyBatis-Plus 的条件构造器，用方法引用（Entity::getXxx）代替字符串列名拼 where 条件
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
// AI 服务客户端（Feign）：远程调 oa-cloud-ai 生成催办话术
import com.oacloud.api.ai.AiClient;
// 统一返回体：code/message/data 三段
import com.oacloud.common.result.R;
import com.oacloud.process.entity.Process;
import com.oacloud.process.entity.ProcessTask;
import com.oacloud.process.entity.ProcessUrge;
import com.oacloud.process.mapper.ProcessMapper;
import com.oacloud.process.mapper.ProcessTaskMapper;
import com.oacloud.process.mapper.ProcessUrgeMapper;
import com.oacloud.process.service.ProcessService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
// @Value：从配置文件/环境变量读取单个配置项
import org.springframework.beans.factory.annotation.Value;
// @Scheduled：声明这是一个定时任务方法
import org.springframework.scheduling.annotation.Scheduled;
// @Component：把本类注册成 Spring Bean，@Scheduled 才会被扫描到
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 第 4 期 · Agent 自动催办。
 *
 * <p>定时扫描「超时仍未审批」的任务，<b>用 AI 生成催办语</b>，然后复用已有的手动催办通道
 * {@link ProcessService#urgeProcess} 落库（写 <code>aoa_process_urge</code> + 追加流程轨迹 + 催办次数 +1），
 * 最后给审批人发一封站内信。</p>
 *
 * <p>三条降级设计，保证「AI 挂了 / 邮件服务挂了」都不会影响催办本身：</p>
 * <ol>
 *   <li>AI 生成失败 → 用固定模板文本；</li>
 *   <li>站内信发送失败 → 只记日志，催办记录已经落库，审批人在待办里照样看得到；</li>
 *   <li>单条任务处理异常 → 捕获后继续处理下一条，不让一条脏数据中断整轮扫描。</li>
 * </ol>
 *
 * <p>默认关闭（<code>oa.process.urge.enabled=false</code>），避免一启动就给全公司发催办。</p>
 */
// @Slf4j（Lombok）：自动生成 log 字段（Slf4j 的实现），下面直接用 log.info/warn/error
@Slf4j
// @Component：注册成 Bean，Spring 的定时任务线程池才能找到并调度本类里的 @Scheduled 方法
@Component
// @RequiredArgsConstructor：为下面所有 final 字段生成构造器，Spring 构造器注入
@RequiredArgsConstructor
public class ProcessAutoUrgeScheduler {

    // 待审任务的状态值，与 aoa_process_task.status 的取值一致（写常量避免各处写死字符串）
    private static final String PENDING = "PENDING";

    /** 查待审任务（status='PENDING' 的全量任务，再逐条过滤超时与冷却） */
    private final ProcessTaskMapper taskMapper;
    /** 按任务上的 processId 取流程主表，拿到发起人与流程名称 */
    private final ProcessMapper processMapper;
    /** 催办记录表：既用于落库，也用于判断"上次催办时间"做冷却 */
    private final ProcessUrgeMapper urgeMapper;
    /** 流程服务：复用现成的手动催办通道（落库 + 轨迹 + 次数 + 通知一次做完） */
    private final ProcessService processService;
    /** AI 服务客户端（Feign）：只用来生成催办话术，调不通就走模板 */
    private final AiClient aiClient;

    // @Value("${配置项:默认值}") —— 从 application.yml 读配置，冒号后面是"没配时的默认值"。
    // 总开关默认 false：避免一部署上线就给全公司发催办
    @Value("${oa.process.urge.enabled:false}")
    private boolean enabled;
    /** 超时阈值（小时）：任务挂这么久没处理才算超时；任务自己有 timeout_at 时以它为准 */
    @Value("${oa.process.urge.threshold-hours:24}")
    private int thresholdHours;
    /** 冷却时间（小时）：同一流程同一审批人催过一次后，这段时间内不再催，防止刷屏 */
    @Value("${oa.process.urge.cooldown-hours:24}")
    private int cooldownHours;
    /** 调 AI 时用的身份ID（系统账号），AI 服务需要 userId 才能读配置与做权限判断 */
    @Value("${oa.process.urge.system-user-id:1}")
    private Long systemUserId;

    /** 定时入口：只负责兜异常，真正的逻辑在 {@link #runOnce(boolean)} */
    // fixedDelayString：上一次执行"结束后"再等这么久执行下一次（不是固定频率，避免上一轮没跑完又开一轮）；
    // 配置 oa.process.urge.fixed-delay-ms 不存在时用默认 3600000 毫秒（1 小时）。
    // initialDelay = 60000：应用启动后先等 60 秒再跑第一轮，避开启动时的初始化高峰
    @Scheduled(fixedDelayString = "${oa.process.urge.fixed-delay-ms:3600000}", initialDelay = 60000)
    public void scheduledRun() {
        // 总开关关闭时直接返回，连查库都不做
        if (!enabled) return;
        try {
            // 定时触发时 respectEnabled 传 true（再校验一次开关，双保险）
            runOnce(true);
        } catch (Exception e) {
            // 最外层兜底：任何未预期异常都只记日志，不能把定时线程打挂
            log.error("Agent 自动催办执行异常", e);
        }
    }

    /**
     * 执行一次扫描。手动触发时忽略 enabled 开关（管理员点按钮就是要立刻跑）。
     *
     * @param respectEnabled 是否受 {@code oa.process.urge.enabled} 开关约束
     * @return 统计信息：scanned / urged / skipped / failed
     */
    public Map<String, Object> runOnce(boolean respectEnabled) {
        // LinkedHashMap 保证返回给前端的键顺序稳定（scanned 在前、failed 在后），便于人眼核对
        Map<String, Object> stat = new LinkedHashMap<>();
        // 需要尊重开关、而开关又是关闭的：不查库，直接回一条说明
        if (respectEnabled && !enabled) {
            stat.put("enabled", false);
            stat.put("message", "Agent 自动催办未开启（oa.process.urge.enabled=false）");
            return stat;
        }
        // LambdaQueryWrapper 是 MyBatis-Plus 的条件构造器：eq(字段方法引用, 值) 等价于 SQL 的 status = 'PENDING'
        // 用方法引用（ProcessTask::getStatus）而不是字符串列名，改字段名时编译期就会报错
        List<ProcessTask> pending = taskMapper.selectList(
                new LambdaQueryWrapper<ProcessTask>().eq(ProcessTask::getStatus, PENDING));
        // 两个计数器：真正催了几条、因为异常失败了几条
        int urged = 0;
        int failed = 0;
        // 逐条处理：超时、冷却、流程状态这些细节判定都在 urgeOne 里
        for (ProcessTask task : pending) {
            try {
                // urgeOne 返回 true 才计入"已催办"
                if (urgeOne(task)) urged++;
            } catch (Exception e) {
                // 单条失败不能让整轮扫描中断，只累计失败数并记 warn（含原因，便于排查）
                failed++;
                log.warn("自动催办单条失败 processId={} assignee={} reason={}",
                        task.getProcessId(), task.getAssigneeId(), e.getMessage());
            }
        }
        // 统计回填：scanned 总扫描数，urged 已催，failed 失败，skipped 命中但不需要催（未超时/冷却中/流程已结束）
        stat.put("enabled", true);
        stat.put("scanned", pending.size());
        stat.put("urged", urged);
        // 跳过数 = 总数 - 已催 - 失败；不需要单独计数，避免三个计数器之和与总数对不上
        stat.put("skipped", pending.size() - urged - failed);
        stat.put("failed", failed);
        // 把本次使用的阈值一起返回，方便排查"为什么这条没被催"（阈值配错了能一眼看出）
        stat.put("thresholdHours", thresholdHours);
        stat.put("cooldownHours", cooldownHours);
        // 只有真的催了才打 info，避免每小时刷一条无用日志
        if (urged > 0) log.info("Agent 自动催办完成：扫描 {} 条，催办 {} 条", pending.size(), urged);
        return stat;
    }

    /**
     * 单条任务处理：依次做"流程还在 → 有审批人 → 已超时 → 不在冷却期"四道过滤，
     * 全部通过才生成催办语并落库+发通知，返回 true 表示这一条真的催了。
     */
    private boolean urgeOne(ProcessTask task) {
        // 第一道：流程主表必须存在且能拿到发起人（发起人是催办的 fromUserId）
        Process p = processMapper.selectById(task.getProcessId());
        if (p == null || p.getUserId() == null) return false;
        // 第二道：任务上必须有审批人，否则不知道该催谁
        if (task.getAssigneeId() == null) return false;
        // 第三道：只催"已经超时"的，没到时间的不打扰
        if (!isOverdue(task)) return false;
        // 第四道：冷却期内不重复催，防止每小时一条把审批人刷烦
        if (inCooldown(task)) return false;

        // 算已等待小时数，写进催办语里（"已等待 N 小时"比空泛的提醒更有说服力）
        long waitedHours = waitedHours(task);
        // 让 AI 生成一句话；AI 不可用时内部会自动降级成模板文本，不会抛出去
        String content = generateContent(p, task, waitedHours);
        // 复用手动催办：写 aoa_process_urge、追加流程轨迹、urge_count +1、发定向通知。
        // 催办语 content 已带【Agent 催办】前缀，通知标题会显示该前缀，无需再单独发第二封站内信。
        // 发起人作为 fromUserId，与手动催办语义一致（流程已终结时会抛异常，由外层捕获）。
        processService.urgeProcess(p.getProcessId(), p.getUserId(), content);
        // 成功催办留一条 info 日志（含等待时长），方便事后核对催办是否生效
        log.info("Agent 自动催办 processId={} assignee={} waitedHours={}",
                p.getProcessId(), task.getAssigneeId(), waitedHours);
        return true;
    }

    /** 超时判定：任务自带 timeout_at 就以它为准，没配就按 create_time + 阈值 */
    private boolean isOverdue(ProcessTask task) {
        // 当前时间戳（毫秒），两种分支都要用
        long now = System.currentTimeMillis();
        // 节点配了超时小时数时，任务生成时就已算出 timeout_at，直接用（各节点阈值可以不同）
        if (task.getTimeoutAt() != null) {
            return task.getTimeoutAt().getTime() < now;
        }
        // 没有 timeout_at 又没有创建时间，无法判定超时，保守地跳过
        if (task.getCreateTime() == null) return false;
        // 兜底：创建时间 + 全局阈值（小时换算成毫秒：1 小时 = 3600_000 毫秒）早于现在即超时
        return task.getCreateTime().getTime() + thresholdHours * 3600_000L < now;
    }

    /** 冷却：同一任务同一审批人，在上次催办后 cooldownHours 小时内不再催 */
    private boolean inCooldown(ProcessTask task) {
        // selectOne：只查一条；三个条件分别是流程、被催人，并按催办时间倒序
        ProcessUrge last = urgeMapper.selectOne(
                new LambdaQueryWrapper<ProcessUrge>()
                        .eq(ProcessUrge::getProcessId, task.getProcessId())
                        .eq(ProcessUrge::getToUserId, task.getAssigneeId())
                        .orderByDesc(ProcessUrge::getCreateTime)
                        .last("LIMIT 1"));
        // last("LIMIT 1") 是"这条 SQL 末尾拼上原文"：配合 orderByDesc 只取最近一次催办，避免一次捞出全部记录
        if (last == null || last.getCreateTime() == null) return false;
        // 上次催办时间 + 冷却小时数 还没到当前时间 → 说明仍在冷却期内，本次跳过
        return last.getCreateTime().getTime() + cooldownHours * 3600_000L > System.currentTimeMillis(); // 上次催办 + 冷却时长 仍晚于现在 → 还在冷却期
    }

    /** 已等待时长（小时），用于把"等了多久"写进催办语，让提醒更有说服力 */
    private long waitedHours(ProcessTask task) {
        // 没有创建时间就按 0 小时处理，避免空指针
        if (task.getCreateTime() == null) return 0;
        // Math.max(0, ...) 防止时钟回拨等异常导致算出负数
        return Math.max(0, (System.currentTimeMillis() - task.getCreateTime().getTime()) / 3600_000L); // 毫秒差除以 3600000 得小时数，负数归 0
    }

    /** AI 生成催办语，失败降级为模板 */
    private String generateContent(Process p, ProcessTask task, long waitedHours) {
        // 先拼好模板：无论 AI 是否可用，最后都能返回一句能看的话
        // String.format：%s 填流程名（为空时用"未命名流程"），%d 填已等待小时数
        String template = String.format("【Agent 自动催办】流程《%s》已等待 %d 小时，请尽快审批。",
                p.getProcessName() == null ? "未命名流程" : p.getProcessName(), waitedHours);
        try {
            // 组装给 AI 的参数：systemPrompt 定角色与输出约束，userPrompt 给具体上下文
            Map<String, Object> request = new LinkedHashMap<>();
            request.put("systemPrompt",
                    "你是企业 OA 系统的审批催办助手。生成一句礼貌、简短的催办提醒，"
                            + "30 字以内，只输出这句话本身，不要编号、不要解释。");
            // 把流程名、节点名、等待时长告诉模型，它才能生成贴合上下文的话
            request.put("userPrompt", String.format(
                    "流程名称：%s\n待审批节点：%s\n已等待：%d 小时\n请生成催办语。",
                    p.getProcessName(), task.getNodeName(), waitedHours));
            // 远程调用（Feign）：第一个参数是调 AI 时使用的用户ID（系统账号），第二个是提示词参数
            R<Map<String, Object>> result = aiClient.generate(systemUserId, request);
            // 三重判断：有响应、业务成功、有数据，才去取文本
            if (result != null && result.isSuccess() && result.getData() != null) {
                // 模型返回的正文在 data.text 里；getOrDefault 防止没有这个键时抛空指针
                String text = String.valueOf(result.getData().getOrDefault("text", "")).trim();
                // 模型有时会返回字符串 "null"，这种也要当作没生成
                if (!text.isEmpty() && !"null".equals(text)) {
                    // 统一加上【Agent 催办】前缀，通知中心里一眼能看出是自动催办
                    return "【Agent 催办】" + text;
                }
            }
        } catch (Exception e) {
            // AI 服务超时/不可用都走这里：只记 warn（带流程ID和原因），不向上抛，催办照样要发出去
            log.warn("AI 生成催办语失败，改用模板 processId={} reason={}",
                    p.getProcessId(), e.getMessage());
        }
        // 降级结果：模板文本
        return template;
    }

    // 催办通知统一由 ProcessServiceImpl.urgeProcess 发出（定向通知，进通知中心）；
    // 这里不再单独发站内邮件，避免同一条催办产生两条消息。
}
