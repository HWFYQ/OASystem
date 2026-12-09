package com.oacloud.ai.service;

import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 办公异常检测。
 *
 * <p>周报和审批助手都是"用户问了才回答"，异常检测反过来：没人问也要把值得注意的事挑出来。
 * 全部用确定性规则扫描本人数据，不调模型，因此可以每天跑、成本为零；
 * 命中后由调用方决定是站内提醒还是丢给 AI 组织一段说明。</p>
 *
 * <p>规则覆盖六类：重复报销、大额支出、连续迟到、任务逾期、审批积压、短期频繁请假。
 * 每条都带判定依据和编号，用户点进去能看到原始单据，不做"黑盒警告"。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AnomalyDetectService {

    // 30 天内迟到 3 次才提示：偶尔一两次可能只是堵车，达到 3 次才像习惯性问题
    private static final int LATE_THRESHOLD = 3;
    // 30 天内请假 4 次以上才提示：正常事假/病假会有零星几次，超过 4 次才值得关注排班
    /** 近 30 天请假超过该天数视为异常信号（4 天），与考勤制度口径一致 */
    private static final int HOLIDAY_THRESHOLD = 4;
    // 待审批停留 48 小时（约两个工作日）算积压，再久就会拖慢整条流程
    private static final int BACKLOG_HOURS = 48;
    // 单笔 5 万元是大额线，与财务制度里的双重审核门槛保持一致
    private static final double LARGE_AMOUNT = 50000;

    /** 直接查库：按库内数据算超时待办、大额报销、频繁请假等信号 */
    private final JdbcTemplate jdbc;
    /** 权限校验：异常检测按 ai:chat 校验，只扫本人数据 */
    private final PermissionGuard permissionGuard;

    /** 扫描当前用户的异常，按严重程度排序返回 */
    public Map<String, Object> detect(Long userId) {
        // 先校验 ai:chat 权限：异常检测只扫本人数据，没有该权限不允许调用
        permissionGuard.require(userId, "ai:chat");

        // 六条规则各自只查本人数据，单条查库失败只记日志并返回空列表，不会拖垮整次扫描
        List<Map<String, Object>> items = new ArrayList<>();
        items.addAll(duplicateExpense(userId));
        items.addAll(largeExpense(userId));
        items.addAll(lateAttendance(userId));
        items.addAll(overdueTasks(userId));
        items.addAll(backlogApprovals(userId));
        items.addAll(frequentHoliday(userId));

        // 排序权重 high=0、medium=1、low=2，数值越小越靠前；同一权重内时间倒序，最近发生的先看
        items.sort(Comparator
                // 第一段：把 level 字符串交给 weight() 转成 0/1/2 再比较，保证 high 永远排最前
                .comparingInt((Map<String, Object> item) -> weight(String.valueOf(item.get("level"))))
                // 第二段：同一档内按 time 字符串倒序（时间已格式化成 yyyy-MM-dd HH:mm，字典序即时间序）
                .thenComparing(item -> String.valueOf(item.get("time")), Comparator.reverseOrder()));

        // 返回结构给前端直接渲染：总数、三档计数、明细；明细里的 refType/refId 用来跳回原始单据
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", items.size());
        // Map.of 是不可变 Map 工厂写法，参数按「键, 值」成对给出，键不允许重复
        result.put("byLevel", Map.of(
                // high 档条数：count() 内部按 level 过滤后计数
                "high", count(items, "high"),
                // medium 档条数
                "medium", count(items, "medium"),
                // low 档条数
                "low", count(items, "low")));
        result.put("items", items);
        // 一条都没命中时补一句正向提示，避免前端整块空白
        if (items.isEmpty()) result.put("notice", "近期没有发现需要特别注意的异常。");
        return result;
    }

    // ==================== 规则 ====================

    /** 重复报销：同一申请人 7 天内出现金额完全相同的报销单，最典型的重复提单信号 */
    private List<Map<String, Object>> duplicateExpense(Long userId) {
        List<Map<String, Object>> items = new ArrayList<>();
        try {
            // 查本人近 7 天的报销单：process_type='bursement' 是报销；
            // status_key 排除 '4'（已驳回）与 '22'（旧版已驳回），避免把废单算成重复；
            // COUNT(*) OVER (PARTITION BY total_money) 是窗口函数，按金额分组顺带算出同额张数，只查一次库；
            // ? 是 userId，total_money > 0 过滤掉金额没填的草稿
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT p.process_id AS refId, p.process_name AS name, p.total_money AS money, "
                            + "p.apply_time AS time, COUNT(*) OVER (PARTITION BY p.total_money) AS sameCount "
                            + "FROM aoa_process p WHERE p.user_id=? AND p.process_type='bursement' "
                            + "AND p.status_key NOT IN ('4','22') AND p.total_money > 0 "
                            + "AND p.apply_time >= DATE_SUB(NOW(), INTERVAL 7 DAY)",
                    userId);
            for (Map<String, Object> row : rows) {
                // sameCount 是同一金额在结果集里的张数，小于 2 说明没人和它重样，直接跳过
                // instanceof 模式匹配：是数字才取 longValue()，否则按 0 处理（COUNT 一般不返回 null）
                long count = row.get("sameCount") instanceof Number number ? number.longValue() : 0;
                if (count < 2) continue;
                // 级别定 high：同额多单最常见的原因就是重复提单，优先让人核对；refType 固定 process 用于跳流程
                items.add(item("high", "重复报销", "近 7 天有 " + count + " 笔金额相同的报销（"
                                + money(row.get("money")) + " 元），可能是重复提单",
                        "核对票据是否重复提交，确认后撤销多余单据",
                        "process", row.get("refId"), row.get("time")));
            }
        } catch (Exception exception) {
            log.debug("重复报销检测失败 userId={}", userId, exception);
        }
        return items;
    }

    /** 大额支出：单笔达到 5 万，提醒走双重审核与合同附件 */
    private List<Map<String, Object>> largeExpense(Long userId) {
        List<Map<String, Object>> items = new ArrayList<>();
        try {
            // 近 30 天单笔达到 5 万的报销：? 依次是 userId、LARGE_AMOUNT；
            // 用 >= 让刚好 5 万也进入提醒，30 天窗口避免把几年前的单据翻出来
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT process_id AS refId, process_name AS name, total_money AS money, apply_time AS time "
                            + "FROM aoa_process WHERE user_id=? AND process_type='bursement' "
                            + "AND total_money >= ? AND apply_time >= DATE_SUB(NOW(), INTERVAL 30 DAY)",
                    userId, LARGE_AMOUNT);
            for (Map<String, Object> row : rows) {
                // 级别定 medium：金额大但属于正常业务，提醒补齐合同与明细即可，不按异常阻断
                items.add(item("medium", "大额支出", "报销 " + money(row.get("money"))
                                + " 元超过双重审核线，需附合同或费用明细",
                        "补齐合同与明细后再提交审批", "process", row.get("refId"), row.get("time")));
            }
        } catch (Exception exception) {
            log.debug("大额支出检测失败 userId={}", userId, exception);
        }
        return items;
    }

    /** 连续迟到：近 30 天迟到 3 次以上，提醒调整通勤或走弹性工时申请 */
    private List<Map<String, Object>> lateAttendance(Long userId) {
        List<Map<String, Object>> items = new ArrayList<>();
        try {
            // 上午或下午任一状态为 '11'（迟到）即算一次迟到，按日期倒序取最近记录；
            // ? 是 userId，CURDATE() 只取日期，统计近 30 天（含今天）
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT attend_date AS day FROM aoa_attends WHERE user_id=? AND (am_status_key='11' OR pm_status_key='11') "
                            + "AND attend_date >= DATE_SUB(CURDATE(), INTERVAL 30 DAY) ORDER BY attend_date DESC",
                    userId);
            // 列表长度就是迟到次数，达到阈值才汇总成一条，避免每次迟到都单独提醒
            if (rows.size() >= LATE_THRESHOLD) {
                // refType 用 attendance 跳到考勤页；考勤没有单据编号，refId 传 null，时间取最近一次迟到日
                items.add(item("medium", "考勤异常", "近 30 天迟到 " + rows.size() + " 次，最近一次 "
                                + Objects.toString(rows.get(0).get("day"), ""),
                        "如因通勤原因，可申请弹性工时；否则注意打卡时间", "attendance", null, rows.get(0).get("day")));
            }
        } catch (Exception exception) {
            log.debug("考勤检测失败 userId={}", userId, exception);
        }
        return items;
    }

    /** 任务逾期：截止时间已过但状态仍是未开始/进行中/已逾期 */
    private List<Map<String, Object>> overdueTasks(Long userId) {
        List<Map<String, Object>> items = new ArrayList<>();
        try {
            // 本人未取消（COALESCE(task_is_cancel,0)=0，NULL 视为未取消）且已过截止时间的任务；
            // status_key '30' 未开始、'31' 进行中、'35' 已逾期，这三种都还没完成；
            // 按截止时间升序取最久的 10 条，防止一次刷出上百条
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT task_id AS refId, task_title AS name, task_end_time AS time "
                            + "FROM aoa_task WHERE task_user_id=? AND COALESCE(task_is_cancel,0)=0 "
                            + "AND task_end_time < NOW() AND status_key IN ('30','31','35') "
                            + "ORDER BY task_end_time ASC LIMIT 10", userId);
            for (Map<String, Object> row : rows) {
                // 每条逾期任务单独成条，便于逐条处理；refId 是 task_id，前端据此打开任务详情
                items.add(item("medium", "任务逾期", "任务「" + Objects.toString(row.get("name"), "")
                                + "」已过截止时间仍未完成",
                        "确认是否延期或调整负责人，避免影响后续排期",
                        "task", row.get("refId"), row.get("time")));
            }
        } catch (Exception exception) {
            log.debug("任务逾期检测失败 userId={}", userId, exception);
        }
        return items;
    }

    /** 审批积压：待我审批且停留超过 48 小时，最容易成为流程卡点 */
    private List<Map<String, Object>> backlogApprovals(Long userId) {
        List<Map<String, Object>> items = new ArrayList<>();
        try {
            // 当前审批人是本人且仍在流转的流程；排除 '4'、'5'、'21'、'22'、'23'
            // （已驳回、已完成、已通过、旧版驳回、已撤销），这些已经不需要我处理；
            // TIMESTAMPDIFF(HOUR, apply_time, NOW()) 直接算出已等待小时数带给前端；
            // 两个 ? 依次是 userId、BACKLOG_HOURS（48），按等待时间升序，卡最久的排前面
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT process_id AS refId, process_name AS name, apply_time AS time, "
                            + "TIMESTAMPDIFF(HOUR, apply_time, NOW()) AS waitHours "
                            + "FROM aoa_process WHERE current_approver_id=? "
                            + "AND status_key NOT IN ('4','5','21','22','23') "
                            + "AND apply_time < DATE_SUB(NOW(), INTERVAL ? HOUR) "
                            + "ORDER BY apply_time ASC LIMIT 10", userId, BACKLOG_HOURS);
            for (Map<String, Object> row : rows) {
                // 审批积压是唯一的高级别：卡在本人这里会直接拖慢整条流程，优先处理
                items.add(item("high", "审批积压", "流程「" + Objects.toString(row.get("name"), "")
                                + "」已在你这里停留 " + Objects.toString(row.get("waitHours"), "0") + " 小时",
                        "建议先处理积压最久的一条，或用批量预审一次看完",
                        "process", row.get("refId"), row.get("time")));
            }
        } catch (Exception exception) {
            log.debug("审批积压检测失败 userId={}", userId, exception);
        }
        return items;
    }

    /** 短期频繁请假：30 天内 4 次以上，提醒关注排班与团队负荷 */
    private List<Map<String, Object>> frequentHoliday(Long userId) {
        List<Map<String, Object>> items = new ArrayList<>();
        try {
            // 近 30 天本人提交的请假（process_type='holiday'），排除已驳回的 '4'/'22'；
            // 只取聚合结果：COUNT(*) 是次数，MAX(apply_time) 是最近一次提交时间；? 只有 userId
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT COUNT(*) AS total, MAX(apply_time) AS time FROM aoa_process "
                            + "WHERE user_id=? AND process_type='holiday' AND status_key NOT IN ('4','22') "
                            + "AND apply_time >= DATE_SUB(NOW(), INTERVAL 30 DAY)", userId);
            if (!rows.isEmpty()) {
                Map<String, Object> row = rows.get(0);
                long total = row.get("total") instanceof Number number ? number.longValue() : 0;
                // 达到阈值才提示，级别定为低：请假是正常权利，只提醒确认工作安排
                if (total >= HOLIDAY_THRESHOLD) {
                    // 请假没有具体单据编号，refType 仍用 process 方便跳审批列表，refId 传 null
                    items.add(item("low", "请假频次", "近 30 天提交 " + total + " 次请假申请",
                            "确认是否已与直属领导沟通过工作安排", "process", null, row.get("time")));
                }
            }
        } catch (Exception exception) {
            log.debug("请假频次检测失败 userId={}", userId, exception);
        }
        return items;
    }

    // ==================== 工具方法 ====================

    /** 时间统一成 yyyy-MM-dd HH:mm：库里取出来常常是 Timestamp.toString() 带 T 的样子 */
    private String formatTime(Object value) {
        if (value == null) return "";
        if (value instanceof java.sql.Timestamp stamp) {
            return stamp.toLocalDateTime().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
        }
        if (value instanceof java.time.LocalDateTime dateTime) {
            return dateTime.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
        }
        String text = Objects.toString(value, "").trim();
        // 字符串兜底：标准时间串前 16 位正好到分钟，顺手把 ISO 格式的 T 换成空格
        if (text.length() >= 16) {
            return text.substring(0, 16).replace('T', ' ');
        }
        return text;
    }

    /** 组装统一异常条目：level 决定颜色与排序，refType/refId 让前端跳回原始单据，time 统一成可读时间 */
    private Map<String, Object> item(String level, String type, String detail, String suggestion,
                                     String refType, Object refId, Object time) {
        Map<String, Object> item = new LinkedHashMap<>();
        // 键 level：原始档位 high/medium/low，排序权重和前端配色都按它判断
        item.put("level", level);
        // levelLabel 是给前端直接展示的中文档位，省得各页面各写一套映射
        item.put("levelLabel", switch (level) {
            case "high" -> "高";
            case "medium" -> "中";
            default -> "低";
        });
        // 键 type/detail/suggestion：异常类型、带数字的说明、给用户的处理建议，前端按这三项渲染卡片
        item.put("type", type);
        item.put("detail", detail);
        item.put("suggestion", suggestion);
        // 键 refType/refId：前端用来跳回原始单据，refType 取 process/task/attendance，refId 可为空
        item.put("refType", refType);
        item.put("refId", refId);
        // 键 time：统一成 yyyy-MM-dd HH:mm；空时间显示空串，避免前端拿到 Timestamp/ISO 串各写一套解析
        item.put("time", formatTime(time));
        return item;
    }

    /** 按级别统计条数：byLevel 里的 high/medium/low 三个数字都由它算，一条明细只会归入一个级别。 */
    private long count(List<Map<String, Object>> items, String level) {
        // stream().filter(...) 只留下 level 相同的那批，count() 直接得到条数
        return items.stream().filter(item -> level.equals(String.valueOf(item.get("level")))).count();
    }

    /** 严重程度转排序权重：high 最靠前（0），其次 medium（1），最后 low（2） */
    private int weight(String level) {
        return switch (level) {
            case "high" -> 0;
            case "medium" -> 1;
            default -> 2;
        };
    }

    /** 金额展示：整数去掉小数点后的 0，非整数保留两位，避免出现 50000.0 这种写法 */
    private String money(Object value) {
        if (value instanceof Number number) {
            double amount = number.doubleValue();
            // Math.rint 取最接近的整数；与原值相等说明本来就是整元，按 long 输出；否则保留两位小数
            return amount == Math.rint(amount) ? String.valueOf((long) amount) : String.format("%.2f", amount);
        }
        return Objects.toString(value, "0");
    }
}
