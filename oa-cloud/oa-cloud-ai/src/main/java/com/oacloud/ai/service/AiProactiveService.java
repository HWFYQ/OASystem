package com.oacloud.ai.service;

import com.oacloud.ai.client.OaInternalClient;
import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * 创新点1·事件触发的主动任务：定时扫描业务事件（超时待办、积压流程、逾期任务、BLOCK 预警），
 * 登记到 aoa_ai_trigger → 复用 AiTriggerService 的 Agent 只读分析 → 推通知。
 *
 * <p>用户不用开口，AI 主动发现值得关注的事；分析结果只是"处理意见"，
 * 决定权仍在人，写操作仍走原来的确认闸门。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiProactiveService {

    /** 直接查库：按近 7 天活跃用户抽样扫描，避免全表轮询 */
    private final JdbcTemplate jdbc;
    /** 业务服务内部客户端：取待办流程与研发预警作为事件来源 */
    private final OaInternalClient client;
    /** 事件触发服务：登记去重并把事件交给智能体分析 */
    private final AiTriggerService triggerService;
    /** 权限校验：主动任务统一校验 ai:proactive:view */
    private final PermissionGuard permissionGuard;

    /** 手动扫描（页面按钮）：扫我名下的事件，返回本次登记数 */
    public Map<String, Object> scanMyEvents(Long userId) {
        // 权限码 ai:proactive:view：主动任务属 AI 增值功能，没有该权限的人连扫描结果都不能看
        permissionGuard.require(userId, "ai:proactive:view");
        // created 统计本次提交登记的次数；同一业务键重复时 register 返回 null 静默跳过，真实新增以 trigger 表唯一键为准
        int created = 0;
        // 待办与研发预警分两个 try：一侧服务不可用只影响自己，另一侧仍能扫描，失败只记 debug
        try {
            // 只看待办前 30 条，避免一次扫描登记太多事件
            List<Map<String, Object>> todos = client.myTodoProcesses(userId, 30);
            for (Map<String, Object> row : todos) { // 逐条待办判断是否积压
                long waitHours = toLong(row.get("waitHours")); // 已等待小时数，取不到按 0
                // 等待超过 48 小时才算积压，阈值太短会频繁打扰用户
                if (waitHours < 48) continue;
                String id = String.valueOf(first(row, "processId", "process_id", "id")); // 流程编号，字段名可能驼峰也可能下划线
                String title = Objects.toString(first(row, "processName", "process_name"), "流程申请"); // 流程名，取不到就叫「流程申请」
                // 业务键 todo:+流程编号保证同一待办只登记一次；payload 键 processId 流程编号、waitHours 已等小时数、applicant 申请人
                triggerService.registerAndProcess(userId, "PROACTIVE_TODO", "todo:" + id,
                        "审批积压 " + waitHours + " 小时：" + title, // 事件标题，直接决定通知里显示什么
                        Map.of("processId", id, "waitHours", waitHours, // Map.of 的参数成对出现：键、值、键、值…最多 10 对
                                "applicant", Objects.toString(first(row, "applicant", "userName"), ""))); // 申请人，取不到给空串
                created++; // 登记成功计数加一
            }
        } catch (Exception e) { log.debug("扫描待办事件失败：{}", e.getMessage()); } // 待办服务挂了不影响研发预警那一段
        try {
            // 研发侧只看 BLOCK（阻塞）级别预警，这是最需要主动提醒用户的类型
            for (Map<String, Object> alert : client.rdmMyAlerts(userId, "BLOCK", 20)) { // 第二个参数是级别，第三个是最多条数
                String id = String.valueOf(first(alert, "alertId", "id")); // 预警编号
                // 业务键 alert:+预警编号去重；payload 键 alertId 预警编号、detail 预警详情（喂给模型核实）
                triggerService.registerAndProcess(userId, "PROACTIVE_ALERT", "alert:" + id,
                        "研发 BLOCK 预警：" + Objects.toString(first(alert, "title", "alertTitle"), "未命名预警"),
                        Map.of("alertId", id, "detail", Objects.toString(first(alert, "detail", "content"), ""))); // 两个键：预警编号、预警详情
                created++; // 计数加一
            }
        } catch (Exception e) { log.debug("扫描研发预警事件失败：{}", e.getMessage()); } // 研发服务不可用也只记日志
        return Map.of("registered", created, "message", created == 0 ? "没有发现新的待处理事件" : "已登记 " + created + " 条事件，AI 正在分析"); // 返回登记条数和给用户看的一句话
    }

    /** 我的主动任务分析列表（复用 trigger 表） */
    public Map<String, Object> list(Long userId, int page) {
        // 列表复用同一权限码，避免从别的入口绕过权限看到他人主动任务
        permissionGuard.require(userId, "ai:proactive:view");
        return triggerService.list(userId, page); // 直接复用事件列表的分页查询
    }

    // cron 六段式：秒 0、分 30、时 8 和 14、日/月不限、? 表示不指定星期，即每天上午和下午各扫一轮
    /** 定时扫描：每天 8:30 和 14:30 各一次，按近期活跃用户抽样扫描，避免全表轮询。 */
    @Scheduled(cron = "0 30 8,14 * * ?")
    public void scheduledScan() {
        // 只取近 7 天有执行记录的前 20 个用户，既覆盖活跃用户又控制扫描量
        List<Long> userIds = jdbc.queryForList(
                "SELECT DISTINCT user_id FROM aoa_ai_execution WHERE create_time > NOW() - INTERVAL 7 DAY LIMIT 20", Long.class); // 第二个参数是结果类型：每行转成 Long
        for (Long userId : userIds) { // 逐个用户扫描
            // 单个用户扫描失败只记日志，不影响其他用户
            try { scanMyEvents(userId); }
            catch (Exception e) { log.warn("定时主动扫描失败 userId={}: {}", userId, e.getMessage()); } // {} 是日志占位符，按顺序填后面的参数
        }
    }

    /** 按候选键顺序取第一个非空值（兼容驼峰和下划线两套字段名）。 */
    private Object first(Map<String, Object> row, String... keys) { // String... 表示可变参数，调用时可传任意多个字段名
        for (String key : keys) if (row.get(key) != null) return row.get(key); // 谁先有值就用谁
        return null; // 都没有就返回 null
    }

    /** 转 long；null 或非数字按 0 处理，避免扫描因脏数据中断。 */
    private long toLong(Object value) {
        try { return value == null ? 0 : Long.parseLong(String.valueOf(value)); } catch (Exception e) { return 0; } // 解析不了就当 0，不让脏数据打断整轮扫描
    }
}
