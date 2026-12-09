package com.oacloud.ai.service;

import com.oacloud.ai.dto.AiScheduledTaskRequest;
import com.oacloud.ai.dto.AiTaskOptions;
import com.oacloud.ai.schedule.AiTaskTiming;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

/**
 * 【演示功能4·AI定时任务】定时任务的创建、调度与执行记录。
 * 数据表：aoa_ai_scheduled_task（任务定义）、aoa_ai_scheduled_run（每次执行记录）。
 * 调度：scan() 每 15 秒扫描到点任务，信号量限流并发，执行结果回写任务状态。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AiScheduledTaskService {
    /** 任务查询的公共列清单：把下划线列名转成前端用的驼峰别名，列表/详情共用同一份 */
    private static final String FIELDS = "task_id AS taskId, name, prompt, mode, frequency, "
            + "execution_time AS time, weekday, run_at AS runAt, enabled, "
            + "next_run_time AS nextRunTime, running_run_id AS runningRunId, "
            + "last_run_time AS lastRunTime, last_status AS lastStatus, run_count AS runCount, "
            + "create_time AS createTime, update_time AS updateTime, options_json AS optionsJson";
    /** 直接读写 aoa_ai_scheduled_task / aoa_ai_scheduled_run（AI 模块自有表，不经业务服务） */
    private final JdbcTemplate jdbc;
    /** 权限校验：按 mode 校验 ai:chat / ai:summarize / ai:draft */
    private final PermissionGuard permissions;
    /** 执行任务时复用对话链路（同样的提示词与工具集），保证定时任务与手动对话结果一致 */
    private final AiAssistantService assistant;
    /** 事务：创建/更新任务时同步写执行记录与通知，失败要一起回滚 */
    private final PlatformTransactionManager transactionManager;
    /** 定时任务专用线程池（见 AiScheduleConfig.aiScheduleExecutor），任务到点在这里执行 */
    private final ThreadPoolTaskExecutor aiScheduleExecutor;
    /** 执行选项解析、历史记忆、邮件投递与重复判定 */
    private final AiScheduleFeatures features;
    /** 任务跑完后的站内通知 */
    private final AiTaskNotificationService notifications;
    /** 产物（Excel/PPT/文档）落库与下载 */
    private final AiArtifactService artifacts;
    /** PPT 大纲解析：模型只出 JSON，pptx 由产物服务渲染 */
    private final AiPptOutlineService pptOutline;
    /** 并发闸门：同时最多跑 2 个定时任务，避免把模型额度与线程池一口气吃满 */
    private final Semaphore slots = new Semaphore(2);

    /** 统一取当前时间：固定用调度时区并抹掉纳秒，避免与数据库里的时间比较时出现毫秒误差 */
    private LocalDateTime now() { return LocalDateTime.now(AiTaskTiming.ZONE).withNano(0); }

    /** 按编号取单个任务（供对话待办跳转打开执行记录，不受列表分页影响） */
    public Map<String, Object> detail(Long userId, Long taskId) {
        permissions.require(userId, "ai:chat");
        List<Map<String, Object>> found = rows("SELECT " + FIELDS + " FROM aoa_ai_scheduled_task WHERE task_id=? AND user_id=?", taskId, userId);
        return found.isEmpty() ? Map.of() : found.get(0);
    }

    /** 我的定时任务全量列表（内部/测试调用用；前端走分页版 list(userId,current,size,search,filter)） */
    public List<Map<String, Object>> list(Long userId) {
        permissions.require(userId, "ai:chat");
        // 不分页版本：只按 user_id 过滤，task_id 倒序即新建的排前面；供内部/测试调用，前端走下面的分页版
        return rows("SELECT " + FIELDS + " FROM aoa_ai_scheduled_task WHERE user_id=? ORDER BY task_id DESC", userId);
    }

    /**
     * 我的定时任务列表：分页 + 搜索 + 状态筛选，口径与项目其它分页列表一致（current/size + records/total）。
     * oa-cloud-ai 不引入 MyBatis-Plus，沿用 JdbcTemplate 手写 LIMIT/OFFSET + COUNT(*)。
     */
    public Map<String, Object> list(Long userId, int current, int size, String search, String filter) {
        permissions.require(userId, "ai:chat");
        int safeCurrent = Math.max(1, current);
        int safeSize = Math.max(1, Math.min(size, 100));
        // 动态拼 WHERE：user_id 是必带条件；args 与 SQL 里的 ? 按顺序一一对应
        StringBuilder where = new StringBuilder(" WHERE user_id=?");
        List<Object> args = new ArrayList<>();
        args.add(userId);
        // 模糊搜索同时匹配 name 和 prompt；关键字两侧加 % 对应 LIKE，SQL 里有两个 ? 所以同一个值要 add 两次
        if (search != null && !search.isBlank()) {
            where.append(" AND (name LIKE ? OR prompt LIKE ?)");
            String keyword = "%" + search.trim() + "%";
            args.add(keyword); args.add(keyword);
        }
        // 状态筛选：enabled=1 是「启用中」、enabled=0 是「已暂停」，其他 filter 值不过滤
        if ("enabled".equals(filter)) where.append(" AND enabled=1");
        else if ("paused".equals(filter)) where.append(" AND enabled=0");
        // 先按同一套 where 查总数，再查当页记录，保证 records 与 total 口径一致
        String clause = where.toString();
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM aoa_ai_scheduled_task" + clause, Long.class, args.toArray());
        // 分页用 LIMIT ? OFFSET ?（项目没引 MyBatis-Plus 分页插件）：OFFSET=(页号-1)*每页条数，两个值追加在参数末尾
        List<Map<String, Object>> records = rows("SELECT " + FIELDS + " FROM aoa_ai_scheduled_task" + clause
                + " ORDER BY task_id DESC LIMIT ? OFFSET ?",
                concat(args, safeSize, (safeCurrent - 1) * safeSize));
        return Map.of("records", records, "total", total == null ? 0 : total);
    }

    /** 合并 SQL 参数：把 where 条件里的值（values）与分页的 LIMIT/OFFSET 两个值拼成一个数组交给 JdbcTemplate */
    private static Object[] concat(List<Object> values, Object... extra) {
        // 先按「条件参数个数 + 额外参数个数」开一个新数组，并把 values 原样复制到前面
        Object[] result = Arrays.copyOf(values.toArray(), values.size() + extra.length);
        // 再把 extra 追加到 result 的尾部：从 result 下标 values.size() 开始写，共写 extra.length 个
        System.arraycopy(extra, 0, result, values.size(), extra.length);
        return result;
    }

    /**
     * 新建或更新定时任务。
     * 关键点：① 先按模式校验权限、再校验投递选项，非法请求在写库前就拦掉；
     * ② 新建时用 SELECT ... FOR UPDATE 锁住用户行，把"每人最多100个"的计数和插入放进同一事务，
     *    防止并发创建突破上限；③ 只有启用的任务才算 next_run_time，停用的留空不参与扫描。
     */
    public Map<String, Object> save(Long userId, Long taskId, AiScheduledTaskRequest request) {
        requireExecution(userId, request.mode());
        AiTaskOptions options = features.validate(userId, request.options());
        LocalDateTime next = AiTaskTiming.next(request.frequency(), request.time(), request.weekday(), request.runAt(), now());
        return tx(() -> {
            if (taskId != null) requireIdle(owner(userId, taskId, true));
            else {
                // Serialize the per-user limit together with concurrent creates.
                jdbc.queryForList("SELECT user_id FROM aoa_user WHERE user_id=? FOR UPDATE", userId);
                Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM aoa_ai_scheduled_task WHERE user_id=?", Integer.class, userId);
                if (count != null && count >= 100) throw new BusinessException("每个账号最多创建100个定时任务");
            }
            // 执行时刻：仅"仅一次"以外的频率才存，避免切换频率后残留旧时刻
            String time = "ONCE".equals(request.frequency()) ? null : request.time();
            // 星期：只有 WEEKLY 才用得上，其它频率置空
            Integer weekday = "WEEKLY".equals(request.frequency()) ? request.weekday() : null;
            // 单次执行时刻：只有 ONCE 才用得上，其它频率置空
            LocalDateTime runAt = "ONCE".equals(request.frequency()) ? request.runAt() : null;
            // taskId 为空表示新建，非空表示修改已有任务
            Long id = taskId;
            if (id == null) {
                id = insert("task_id", "INSERT INTO aoa_ai_scheduled_task "
                                + "(user_id,name,prompt,mode,frequency,execution_time,weekday,run_at,enabled,next_run_time,create_time,update_time) "
                                + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                        userId, request.name().trim(), request.prompt().trim(), request.mode(), request.frequency(),
                        time, weekday, runAt, request.enabled(), request.enabled() ? next : null, now(), now());
            } else {
                jdbc.update("UPDATE aoa_ai_scheduled_task SET name=?,prompt=?,mode=?,frequency=?,execution_time=?,"
                                + "weekday=?,run_at=?,enabled=?,next_run_time=?,update_time=? WHERE task_id=? AND user_id=?",
                        request.name().trim(), request.prompt().trim(), request.mode(), request.frequency(), time,
                        weekday, runAt, request.enabled(), request.enabled() ? next : null, now(), id, userId);
            }
            jdbc.update("UPDATE aoa_ai_scheduled_task SET options_json=? WHERE task_id=?", features.json(options), id);
            return owner(userId, id, false);
        });
    }

    /**
     * 启用 / 停用任务。
     * 开启前要重新走一遍权限与投递选项校验（期间角色可能被收回、邮箱可能失效）；
     * 停用时把 next_run_time 置空，扫描器就不会再捡到它。
     */
    public Map<String, Object> setEnabled(Long userId, Long taskId, Boolean enabled) {
        // enabled 传 null 直接拒绝：开关必须明确 true/false，不能靠默认值猜
        if (enabled == null) throw new BusinessException("请指定是否启用");
        return tx(() -> {
            Map<String, Object> task = owner(userId, taskId, true);
            requireIdle(task);
            // 开启前重跑权限与投递选项校验：停用期间角色可能被收回、邮箱可能失效
            if (enabled) {
                requireExecution(userId, (String) task.get("mode"));
                features.validate(userId, features.options(task.get("optionsJson")));
            }
            // 启用时按当前时间重算 next_run_time；停用则置 null，扫描器的 next_run_time<=? 条件就再也捡不到它
            LocalDateTime next = enabled ? next(task, now()) : null;
            jdbc.update("UPDATE aoa_ai_scheduled_task SET enabled=?,next_run_time=?,update_time=? WHERE task_id=? AND user_id=?",
                    enabled, next, now(), taskId, userId);
            return owner(userId, taskId, false);
        });
    }

    /**
     * 删除任务：连同执行记录、站内通知一起清掉。
     * 先 requireIdle 拒绝删除执行中的任务，避免删了定义还在后台跑。
     */
    public void delete(Long userId, Long taskId) {
        tx(() -> {
            requireIdle(owner(userId, taskId, true));
            // 三张表按依赖顺序删：通知 → 执行记录 → 任务定义；user_id 一并作为条件，防止越权删别人的任务
            jdbc.update("DELETE FROM aoa_ai_task_notification WHERE task_id=? AND user_id=?", taskId, userId);
            jdbc.update("DELETE FROM aoa_ai_scheduled_run WHERE task_id=? AND user_id=?", taskId, userId);
            jdbc.update("DELETE FROM aoa_ai_scheduled_task WHERE task_id=? AND user_id=?", taskId, userId);
            return null;
        });
    }

    /**
     * 任务执行记录分页（每页 10 条）。
     * page 做了上下限夹紧，防止前端传负数或极大值导致 SQL 偏移量异常。
     */
    public Map<String, Object> runs(Long userId, Long taskId, int page) {
        owner(userId, taskId, false);
        // page 夹在 1~1000000：防止前端传 0/负数让 OFFSET 为负，或传极大值一次扫全表
        int safePage = Math.max(1, Math.min(page, 1000000));
        // 每页固定 10 条（LIMIT 10 写死在 SQL 里），run_id 倒序即最近一次在最前；OFFSET 由 (page-1)*10 算出
        List<Map<String, Object>> items = rows("SELECT run_id AS runId, trigger_type AS triggerType, status, prompt, mode, "
                        + "result,error_message AS errorMessage,conversation_id AS conversationId,delivery_json AS deliveryJson,"
                        + "started_at AS startedAt,finished_at AS finishedAt FROM aoa_ai_scheduled_run "
                        + "WHERE task_id=? AND user_id=? ORDER BY run_id DESC LIMIT 10 OFFSET ?",
                taskId, userId, (safePage - 1) * 10);
        // 总数单独查，前端据此算总页数；? 依次是 task_id、user_id，与页面上「共 N 次」对应
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM aoa_ai_scheduled_run WHERE task_id=? AND user_id=?", Long.class, taskId, userId);
        return Map.of("items", items, "total", total == null ? 0 : total, "page", safePage);
    }

    /**
     * 手动立即执行一次。
     * 用信号量 tryAcquire 限流（最多 2 个并发），拿不到直接提示稍后重试；
     * 领取（claim）成功后异步 dispatch，接口立刻返回 runId，前端靠轮询执行记录看结果。
     */
    public Map<String, Object> runNow(Long userId, Long taskId) {
        owner(userId, taskId, false);
        // slots 是全局并发闸门（最多 2 个，字段处 new Semaphore(2)）：拿不到直接提示稍后重试，不排队
        if (!slots.tryAcquire()) throw new BusinessException("执行中的任务较多，请稍后重试");
        Job job;
        try {
            // 手动触发：claim 在事务里加行锁领取执行权并写一条 RUNNING 记录；返回 null 前不会占住额度
            job = claim(userId, taskId, false);
        } catch (RuntimeException e) {
            slots.release();
            throw e;
        }
        // 丢给线程池异步跑，接口立即返回 runId；前端轮询 runs() 看最终结果
        dispatch(job);
        return Map.of("runId", job.runId(), "status", "RUNNING");
    }

    /**
     * 定时调度入口：每 15 秒扫描一次到点任务。
     * 顺序不能乱：先对账上次的投递回执（补记成功/失败）、再恢复卡死的任务，
     * 最后才领取新任务——否则崩溃遗留的 DELIVERING 记录会一直占着，新任务也永远不结束。
     * 每次最多取 20 条，避免一轮扫描把所有资源吃满。
     */
    @Scheduled(fixedDelayString = "${oa.ai.schedule.scan-delay-ms:15000}", initialDelay = 15000)
    public void scan() {
        // 由 @Scheduled 固定延迟触发：默认 15 秒一轮（oa.ai.schedule.scan-delay-ms 可覆盖），启动后再等 15 秒才开始
        // 不用 cron 表达式：任务的频率/时间在保存时已由 AiTaskTiming 算成具体的 next_run_time，扫描只比较时间
        try {
            // 顺序不能换：先给上次没等到回执的记录定性，再清理卡死任务，最后才领取新任务
            reconcileDeliveries();
            recoverInterrupted();
            // ? 是当前时间：只捡已启用（enabled=1）、没有正在执行（running_run_id 为空）、且 next_run_time 已到点的任务
            // 一次最多 20 条，避免一轮扫描把信号量与线程池吃满
            List<Map<String, Object>> due = jdbc.queryForList("SELECT task_id,user_id FROM aoa_ai_scheduled_task "
                    + "WHERE enabled=1 AND running_run_id IS NULL AND next_run_time<=? ORDER BY next_run_time LIMIT 20", now());
            for (Map<String, Object> task : due) {
                // 信号量拿不到就 break：本轮并发已满，剩下的任务下一轮（15 秒后）再捡
                if (!slots.tryAcquire()) break;
                Job job;
                try {
                    job = claim(((Number) task.get("user_id")).longValue(), ((Number) task.get("task_id")).longValue(), true);
                } catch (RuntimeException e) {
                    slots.release();
                    log.warn("AI定时任务领取失败 taskId={}", task.get("task_id"), e);
                    continue;
                }
                // claim 返回 null 表示到点条件已被并发改掉（例如被别的实例领走），要归还信号量再继续
                if (job == null) slots.release();
                else dispatch(job);
            }
        } catch (Exception e) {
            log.error("AI定时任务扫描失败，请确认已执行20261031_ai_scheduled_tasks.sql和20261031_ai_schedule_extensions.sql", e);
        }
    }

    /**
     * 领取一次执行权（手动与定时共用）。
     * 事务内用 FOR UPDATE 锁任务行，多实例部署时也只有一台能领到，防止同一任务被重复执行。
     * 定时触发时再核对一遍"已启用 + 已到点 + 当前没有在执行"，任一不满足返回 null；
     * 领取成功后立刻写 running_run_id 占位、推进 next_run_time、run_count+1。
     * 一次性任务跑完即自动停用（enabled=false），不需要再算下次时间。
     */
    private Job claim(Long userId, Long taskId, boolean scheduled) {
        return tx(() -> {
            // Row lock coordinates manual runs and scans across service instances.
            Map<String, Object> task = ownerRow(userId, taskId, true);
            if (scheduled && (!Boolean.TRUE.equals(task.get("enabled"))
                    || task.get("nextRunTime") == null || date(task.get("nextRunTime")).isAfter(now())
                    || task.get("runningRunId") != null)) return null;
            requireIdle(task);
            if (!scheduled) requireExecution(userId, (String) task.get("mode"));
            LocalDateTime started = now();
            Long runId = insert("run_id", "INSERT INTO aoa_ai_scheduled_run "
                            + "(task_id,user_id,trigger_type,status,prompt,mode,started_at) VALUES (?,?,?,'RUNNING',?,?,?)",
                    taskId, userId, scheduled ? "SCHEDULED" : "MANUAL", task.get("prompt"), task.get("mode"), started);
            LocalDateTime nextRun = null;
            boolean enabled = Boolean.TRUE.equals(task.get("enabled"));
            // A manual run leaves the configured schedule intact.
            if (scheduled) {
                if ("ONCE".equals(task.get("frequency"))) enabled = false;
                else nextRun = next(task, started);
            } else if (task.get("nextRunTime") != null) nextRun = date(task.get("nextRunTime"));
            jdbc.update("UPDATE aoa_ai_scheduled_task SET running_run_id=?,last_run_time=?,last_status='RUNNING',"
                            + "run_count=run_count+1,enabled=?,next_run_time=?,update_time=? WHERE task_id=?",
                    runId, started, enabled, nextRun, started, taskId);
            AiTaskOptions options = features.options(task.get("optionsJson"));
            jdbc.update("UPDATE aoa_ai_scheduled_run SET options_json=? WHERE run_id=?", features.json(options), runId);
            return new Job(taskId, runId, userId, (String) task.get("mode"), (String) task.get("prompt"), options);
        });
    }

    /** 收件人展示名：按邮箱/登录名查用户表，拼出「何雨女士」这样的真实姓名+称谓，查不到才退回邮箱。 */
    private String recipientLabel(List<String> mails) {
        if (mails == null || mails.isEmpty()) return "";
        List<String> labels = new ArrayList<>();
        for (String mail : mails) {
            if (mail == null || mail.isBlank()) continue;
            String prefix = mail.contains("@") ? mail.substring(0, mail.indexOf('@')) : mail;
            String name = mail;
            String title = "";
            try {
                Map<String, Object> u = jdbc.queryForList(
                        "SELECT user_realname,user_sex FROM aoa_user WHERE company_email=? OR personal_mail=? OR user_name=? LIMIT 1",
                        mail, mail, prefix).stream().findFirst().orElse(null);
                if (u != null) {
                    Object real = u.get("user_realname");
                    if (real != null && !real.toString().isBlank()) name = real.toString();
                    Object sex = u.get("user_sex");
                    if ("女".equals(sex)) title = "女士";
                    else if ("男".equals(sex)) title = "先生";
                }
            } catch (Exception ignored) { /* 查不到用户时保留邮箱，不让正文生成失败 */ }
            labels.add(name + title);
        }
        return String.join("、", labels);
    }

    /**
     * 异步执行任务（跑在 aiScheduleExecutor 线程池里）。
     * 三步：调 AI 拿结果 → 按需投递邮件 → 回写成功/失败。
     * 投递环节做了"先落库再发"的防重设计：先把状态改成 DELIVERING 并记下投递意图，
     * 再真正调用外部邮件服务；即使中途崩溃，重启后也只会去核对回执、不会重发第二封。
     */
    private void dispatch(Job job) {
        try {
            aiScheduleExecutor.execute(() -> {
                try {
                    // 执行前再校验一次：任务可能是在停用 AI 之前建的，账号也可能已停用
                    requireExecution(job.userId(), job.mode());
                    // 校验投递配置（发件账号、收件人、授权），不通过直接失败，不发半截邮件
                    features.validate(job.userId(), job.options());
                    // 取最近几次输出作为去重参考（按 options.memoryEnabled/memoryCount）
                    List<String> history = features.history(job.userId(), job.taskId(), job.options());
                    // 邮件任务：把"收件人是谁、正文写给谁"显式告诉模型。
                    // 「给何雨发邮件，内容是通知人事部开会」应写成「请你通知人事部开会」，
                    // 不能写成面向第三方的公开通知（如「尊敬的人事部全体成员」）。
                    // 内容里的「凌晨一点」这类时刻，用户没写日期就按执行当天，不许模型自己改到明天
                    String noDateRule = "任务内容里的「凌晨一点/下午三点」等时刻，用户没说明天/后天/几月几号时"
                            + "一律按执行当天理解，不要自行顺延到明天。";
                    String content = job.prompt() + "\n" + noDateRule;
                    AiTaskOptions taskOptions = job.options();
                    if (!"NONE".equals(taskOptions.deliveryAction())
                            && taskOptions.mailTo() != null && !taskOptions.mailTo().isEmpty()) {
                        content = "【邮件收件人（真实姓名+称谓）】" + recipientLabel(taskOptions.mailTo()) + "\n"
                                + "称呼必须使用上面的真实姓名与称谓（如「何雨女士、成毅先生」），禁止使用邮箱前缀，"
                                + "禁止写「女士/先生」这种二选一写法。\n"
                                + "【任务内容】" + job.prompt() + "\n" + noDateRule + "\n"
                                + "【强制改写规则】收件人只是代你传达通知的人，不是被通知的第三方，也不是参会人。"
                                + "任务内容只要以「通知<部门/团队>」开头（如「通知人事部…」），正文第一段必须出现"
                                + "「请你通知XX…」句式（XX = 被通知的部门/团队，本例必须是「请你通知人事部…」）；"
                                + "严禁写成「尊敬的人事部…」「请您准时参加」「请您参加会议」，严禁把收件人写成参会对象，"
                                + "也不要在正文里出现收件人邮箱或方括号落款占位符。";
                    }
                    // 真正调模型：定时链路只挂只读工具，prompt 里已注入历史输出与时间上下文
                    Map<String, Object> reply = assistant.scheduledChat(job.userId(), job.mode(), content, features.context(history));
                    // 模型返回的正文：空内容视为失败，避免发出一封空邮件
                    String result = (String) reply.get("content");
                    if (result == null || result.isBlank()) throw new BusinessException("AI未返回有效内容，本次未投递邮件");
                    // 本次执行落在哪个会话：回执消息与后续追溯都靠它
                    Long conversationId = ((Number) reply.get("conversationId")).longValue();
                    // 与历史输出比对：内容重复就只记录不投递，避免每天给用户发同样的邮件
                    if (features.duplicate(result, history)) {
                        finish(job, result, conversationId, "本次内容与历史结果重复，已阻止邮件投递；请调整任务要求");
                        return;
                    }
                    // PPT 汇报模式：模型返回的是大纲 JSON，这里解析后渲染成 pptx 落产物库。
                    // 邮件正文不塞 JSON，改成文件编号与查看路径（邮件服务不支持附件，产物下载需登录）。
                    String delivered = result;
                    if ("REPORT_PPT".equals(job.mode())) {
                        var artifact = artifacts.createForSchedule(job.userId(), job.runId(),
                                "定时汇报PPT-" + job.runId(), pptOutline.parse(result));
                        delivered = "本次定时任务已生成演示文稿：" + artifact.get("fileName")
                                + "（文件编号 " + artifact.get("artifactId") + "）。\n"
                                + "请在 OA 系统 AI 助手 → 定时任务 → 该任务的执行记录中查看与下载。\n\n"
                                + "任务内容：" + job.prompt();
                        result = delivered;
                    }
                    if (!"NONE".equals(job.options().deliveryAction())) {
                        // Persist output and delivery intent before the remote side effect. Never replay a send after a crash.
                        int changed = jdbc.update("UPDATE aoa_ai_scheduled_run SET result=?,conversation_id=?,status='DELIVERING',delivery_json=?,delivery_started_at=? "
                                + "WHERE run_id=? AND status='RUNNING'", result, conversationId,
                                features.json(Map.of("status", "PENDING", "action", job.options().deliveryAction())), now(), job.runId());
                        if (changed == 0) return;
                        try {
                            Map<String, Object> receipt = features.deliver(job.userId(), job.runId(), job.options(), delivered);
                            int updated = jdbc.update("UPDATE aoa_ai_scheduled_run SET delivery_json=? WHERE run_id=? AND status='DELIVERING'",
                                    features.json(receipt), job.runId());
                            if (updated == 0) return;
                            if ("PENDING".equals(receipt.get("status"))) return;
                            if (!Set.of("DRAFT", "SENT").contains(String.valueOf(receipt.get("status"))))
                                throw new BusinessException("邮件投递失败或状态不明，请核对发件箱后再操作");
                        } catch (Exception e) {
                            // Poll the idempotent receipt next scan, including when the HTTP response was lost.
                            log.warn("邮件投递待核对 runId={}", job.runId(), e);
                            return;
                        }
                    }
                    finish(job, result, conversationId, null);
                } catch (Exception e) {
                    log.warn("AI定时任务执行失败 taskId={} runId={}", job.taskId(), job.runId(), e);
                    finish(job, null, null, e instanceof BusinessException ? e.getMessage() : "AI执行失败，请检查模型服务后手动重试");
                } finally {
                    slots.release();
                }
            });
        } catch (RuntimeException e) {
            slots.release();
            finish(job, null, null, "任务执行器繁忙或服务正在关闭，请手动重试");
        }
    }

    /**
     * 收尾：把执行记录置为 SUCCESS/FAILED，并释放任务的 running_run_id。
     * 条件更新 status IN ('RUNNING','DELIVERING') 是关键：只有真正被这次执行占住的行才会被改，
     * 已被恢复逻辑标成 FAILED 的旧记录不会被误覆盖。
     * 若配置了投递且本次失败，直接停用任务（enabled=0），防止下次继续发出错误内容。
     */
    private void finish(Job job, String result, Long conversationId, String error) {
        tx(() -> {
            // 先 FOR UPDATE 锁任务行，避免与 recoverInterrupted 或人工操作同时改同一个任务
            jdbc.queryForList("SELECT task_id FROM aoa_ai_scheduled_task WHERE task_id=? FOR UPDATE", job.taskId());
            // 执行记录状态机：RUNNING（已领取）→ DELIVERING（投递意图已落库，delivery_json 内另有 PENDING/SENT 等回执状态）→ SUCCESS/FAILED（本方法统一收尾）
            // 条件更新 status IN ('RUNNING','DELIVERING')：只改本次执行占住的行，已被恢复逻辑标成 FAILED 的旧记录不会被覆盖
            int changed = jdbc.update("UPDATE aoa_ai_scheduled_run SET status=?,result=?,conversation_id=?,error_message=?,finished_at=? "
                            + "WHERE run_id=? AND status IN ('RUNNING','DELIVERING')",
                    error == null ? "SUCCESS" : "FAILED", result, conversationId,
                    error == null ? null : error.substring(0, Math.min(error.length(), 1000)), now(), job.runId());
            // changed=0 说明这行已被别的流程收尾，下面释放 running_run_id、发通知都不再重复做
            if (changed > 0) {
                jdbc.update("UPDATE aoa_ai_scheduled_task SET running_run_id=NULL,last_status=?,update_time=? "
                            + "WHERE task_id=? AND running_run_id=?",
                    error == null ? "SUCCESS" : "FAILED", now(), job.taskId(), job.runId());
                // 配了投递却执行失败 → 直接停用任务（enabled=0、next_run_time 置空），防止下一轮继续把错误内容发出去
                if (error != null && !"NONE".equals(job.options().deliveryAction())) {
                    jdbc.update("UPDATE aoa_ai_scheduled_task SET enabled=0,next_run_time=NULL WHERE task_id=?", job.taskId());
                }
                // notifyInApp 为真才写站内通知，通知带执行状态与对话编号，前端点开能直接看结果
                if (job.options().notifyInApp()) notifications.publish(job.taskId(), job.runId(), error == null ? "SUCCESS" : "FAILED", conversationId);
            }
            return null;
        });
    }

    /**
     * 恢复中断任务：超过 30 分钟还挂在 RUNNING/DELIVERING 的执行视为卡死（多半是服务重启）。
     * 处理方式是"标记失败 + 停用任务 + 把投递状态记为 UNKNOWN"，而不是重跑——
     * 因为无法确定上次的工具调用是否已经产生副作用，重跑可能重复发邮件。
     */
    private void recoverInterrupted() {
        // Never replay uncertain tool calls after a crash. Pause the task for review.
        tx(() -> {
            // 找出 30 分钟前开跑、但 running_run_id 还没清掉的任务（正常执行完会清空），加锁防止与执行线程互相改
            List<Map<String, Object>> stale = jdbc.queryForList("SELECT task_id,running_run_id FROM aoa_ai_scheduled_task "
                    + "WHERE running_run_id IS NOT NULL AND last_run_time<? FOR UPDATE", now().minusMinutes(30));
            for (Map<String, Object> task : stale) {
                // 把这次执行记录标失败并写明原因（不是重跑，而是让人工核对后手动恢复）
                jdbc.update("UPDATE aoa_ai_scheduled_run SET status='FAILED',error_message=?,finished_at=? "
                                + "WHERE run_id=? AND status IN ('RUNNING','DELIVERING')",
                        "执行中断或超过30分钟，任务已暂停，请检查执行结果后手动恢复", now(), task.get("running_run_id"));
                jdbc.update("UPDATE aoa_ai_scheduled_run SET delivery_json=? WHERE run_id=? AND delivery_started_at IS NOT NULL",
                        features.json(Map.of("status", "UNKNOWN")), task.get("running_run_id"));
                jdbc.update("UPDATE aoa_ai_scheduled_task SET running_run_id=NULL,last_status='FAILED',enabled=0,"
                        + "next_run_time=NULL,update_time=? WHERE task_id=?", now(), task.get("task_id"));
                var run = jdbc.queryForMap("SELECT options_json,conversation_id FROM aoa_ai_scheduled_run WHERE run_id=?", task.get("running_run_id"));
                if (features.options(run.get("options_json")).notifyInApp()) notifications.publish(((Number) task.get("task_id")).longValue(),
                        ((Number) task.get("running_run_id")).longValue(), "FAILED", run.get("conversation_id") == null ? null : ((Number) run.get("conversation_id")).longValue());
            }
            return null;
        });
    }

    /**
     * 按执行模式校验权限：定时任务会真正调用 AI 并可能发邮件，
     * 所以除了基础的 ai:chat，还要按模式要求 ai:summarize / ai:draft 等更细的权限，
     * 并且账号必须是活跃状态（离职/停用账号不能继续跑任务）。
     */
    private void requireExecution(Long userId, String mode) {
        permissions.require(userId, "ai:chat");
        // 账号必须是活跃状态：离职/停用账号不能继续定时消耗模型额度、往邮箱发东西
        if (!permissions.isAccountActive(userId)) throw new BusinessException("当前账号不可使用AI助手");
        // 按模式追加更细权限：CHAT→ai:chat、SUMMARIZE→ai:summarize、NOTICE/MAIL/REPORT/REPORT_PPT→ai:draft
        permissions.require(userId, switch (mode) {
            case "CHAT" -> "ai:chat";
            case "SUMMARIZE" -> "ai:summarize";
            case "NOTICE", "MAIL", "REPORT", "REPORT_PPT" -> "ai:draft";
            default -> throw new BusinessException("不支持的AI助手模式");
        });
    }

    /** 取任务并校验归属（带权限检查，对外方法统一走这里）；lock=true 时加行锁用于写操作 */
    private Map<String, Object> owner(Long userId, Long taskId, boolean lock) {
        permissions.require(userId, "ai:chat");
        return ownerRow(userId, taskId, lock);
    }

    /**
     * 按 task_id + user_id 查任务，查不到即报"不存在或无权访问"。
     * 用 user_id 一起做查询条件而不是查出来再比对，天然防越权。
     * enabled 字段在 MySQL 里是 0/1，这里统一转成 Boolean 给上层用。
     */
    private Map<String, Object> ownerRow(Long userId, Long taskId, boolean lock) {
        // task_id 与 user_id 一起做查询条件而不是查出来再比对，天然防越权；lock=true 时拼 FOR UPDATE 供写操作用
        List<Map<String, Object>> tasks = rows("SELECT " + FIELDS
                + " FROM aoa_ai_scheduled_task WHERE task_id=? AND user_id=?" + (lock ? " FOR UPDATE" : ""), taskId, userId);
        if (tasks.isEmpty()) throw new BusinessException("任务不存在或无权访问");
        Map<String, Object> task = tasks.get(0);
        // enabled 在 MySQL 里是 0/1，这里统一转成 Boolean 交给上层，避免每个调用点各写一套判断
        Object value = task.get("enabled");
        task.put("enabled", Boolean.TRUE.equals(value) || value instanceof Number n && n.intValue() == 1);
        return task;
    }

    /** 任务必须空闲才能改配置/删/执行：running_run_id 非空说明上一次还没跑完 */
    private void requireIdle(Map<String, Object> task) {
        if (task.get("runningRunId") != null) throw new BusinessException("任务正在执行，请完成后再操作");
    }

    /** 从任务配置里还原调度参数并算出下次执行时间（改配置后重新排期用） */
    private LocalDateTime next(Map<String, Object> task, LocalDateTime after) {
        Number weekday = (Number) task.get("weekday");
        return AiTaskTiming.next((String) task.get("frequency"), (String) task.get("time"),
                weekday == null ? null : weekday.intValue(), date(task.get("runAt")), after);
    }

    /**
     * 把数据库取出的时间值统一转成 LocalDateTime。
     * 三种来源都要兼容：JDBC 的 Timestamp、已转好的 LocalDateTime、以及字符串。
     */
    private LocalDateTime date(Object value) {
        return value == null ? null : value instanceof Timestamp stamp ? stamp.toLocalDateTime()
                : value instanceof LocalDateTime time ? time : LocalDateTime.parse(value.toString());
    }

    /**
     * 查询并统一出参格式：时间转字符串、enabled 转布尔、JSON 字段反序列化成对象。
     * 这样前端拿到的是可直接渲染的结构，不用自己再解析一遍。
     */
    private List<Map<String, Object>> rows(String sql, Object... args) {
        List<Map<String, Object>> result = jdbc.queryForList(sql, args);
        // 先把 Timestamp 统一转成 ISO 字符串：不同驱动返回类型不一致，前端也不该自己格式化时间
        for (Map<String, Object> row : result) row.replaceAll((key, value) ->
                value instanceof Timestamp timestamp ? timestamp.toLocalDateTime().toString() : value);
        // 再逐行转换出参：enabled→布尔、optionsJson→options 对象、deliveryJson→delivery 对象
        for (Map<String, Object> row : result) {
            if (row.containsKey("enabled")) {
                Object enabled = row.get("enabled");
                row.put("enabled", Boolean.TRUE.equals(enabled) || enabled instanceof Number n && n.intValue() == 1);
            }
            if (row.containsKey("optionsJson")) row.put("options", features.options(row.get("optionsJson")));
            // deliveryJson 是回执原文的 JSON 串，转成对象后删掉原键，避免前端同时看到两份
            if (row.containsKey("deliveryJson")) row.put("delivery", features.object(row.remove("deliveryJson")));
        }
        return result;
    }

    /** 插入并回取自增主键（GeneratedKeyHolder 按指定列名取 key） */
    private Long insert(String keyColumn, String sql, Object... args) {
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        // prepareStatement 显式指定自增列名（task_id / run_id），GeneratedKeyHolder 才能按 keyColumn 取回主键
        jdbc.update(connection -> {
            var statement = connection.prepareStatement(sql, new String[] { keyColumn });
            // JDBC 参数下标从 1 开始，args 顺序必须与 SQL 里的 ? 完全一致
            for (int i = 0; i < args.length; i++) statement.setObject(i + 1, args[i]);
            return statement;
        }, key);
        // 驱动没回传主键时 getKey 为 null，这里直接抛错，而不是返回 0 让上层拿错 id 去查数据
        return Objects.requireNonNull(key.getKey()).longValue();
    }

    /** 编程式事务包装：JdbcTemplate 不是声明式事务方法，这里用 TransactionTemplate 保证多表更新原子性 */
    private <T> T tx(Supplier<T> operation) {
        return new TransactionTemplate(transactionManager).execute(status -> operation.get());
    }

    /**
     * 对账投递回执：处理卡在 DELIVERING 的执行记录（上次发邮件后没等到结果就重启了）。
     * 向邮件模块查询实际投递状态：PENDING 或刚发出 2 分钟内的 NOT_FOUND 继续等下一轮；
     * 其余状态按 SENT/DRAFT 判定成功，其他一律记失败并停用任务——只核对，绝不重发。
     */
    private void reconcileDeliveries() {
        // 只捞卡在 DELIVERING 的记录（最多 100 条）：这是「投递意图已落库、但没等到回执」的中间态
        var pending = jdbc.queryForList("SELECT * FROM aoa_ai_scheduled_run WHERE status='DELIVERING' ORDER BY run_id LIMIT 100");
        for (var run : pending) {
            Long runId = ((Number) run.get("run_id")).longValue();
            Long userId = ((Number) run.get("user_id")).longValue();
            try {
                // 向邮件模块查真实投递状态，只读不写；这一步绝不重发邮件
                var receipt = features.deliveryStatus(userId, runId);
                String status = String.valueOf(receipt.get("status"));
                // 回执原样落库方便管理页核对；WHERE status='DELIVERING' 保证不覆盖已经收尾的行
                jdbc.update("UPDATE aoa_ai_scheduled_run SET delivery_json=? WHERE run_id=? AND status='DELIVERING'", features.json(receipt), runId);
                // PENDING=邮件还在排队；NOT_FOUND 且发出不到 2 分钟=回执可能还没生成，都留到下一轮再查
                if ("PENDING".equals(status) || "NOT_FOUND".equals(status)
                        && date(run.get("delivery_started_at") == null ? run.get("started_at") : run.get("delivery_started_at")).isAfter(now().minusMinutes(2))) continue;
                Job job = new Job(((Number) run.get("task_id")).longValue(), runId, userId, (String) run.get("mode"),
                        (String) run.get("prompt"), features.options(run.get("options_json")));
                // 回执落定后复用 finish 收尾：SENT/DRAFT 记成功，其余记失败并停用任务
                boolean success = Set.of("SENT", "DRAFT").contains(status);
                // 失败文案写明「不会自动重发」：这里核对的是发件箱，崩在投递中也不补发第二封
                tx(() -> {
                    finish(job, (String) run.get("result"), run.get("conversation_id") == null ? null : ((Number) run.get("conversation_id")).longValue(),
                            success ? null : "邮件未全部投递成功或状态不明，任务已暂停，请核对发件箱（不会自动重发）");
                    return null;
                });
            // 单条查询失败只记日志：留到下一轮继续对账，不影响其它记录
            } catch (Exception e) { log.warn("查询定时邮件投递状态失败 runId={}", runId, e); }
        }
    }

    /** 一次执行的内存快照：领取时把任务配置固化下来，异步线程里只认这份快照，不再回查数据库 */
    private record Job(Long taskId, Long runId, Long userId, String mode, String prompt, AiTaskOptions options) {}
}