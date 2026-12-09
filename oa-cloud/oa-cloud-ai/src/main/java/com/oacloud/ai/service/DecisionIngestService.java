package com.oacloud.ai.service;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.ai.support.ProcessNames;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 审批结论回灌知识库。
 *
 * <p>知识库原来只有规章制度，问答只能回答「规定是什么」，回答不了「这种情况以前怎么判的」。
 * 流程办结后把申请事实、各节点意见、最终结果和判断依据整理成一段结构化文本写进知识库，
 * 之后审批人问「上次类似的大额报销是怎么处理的」就能检索到真实先例。</p>
 *
 * <p>做法是定时增量扫描而不是在流程服务里回调：AI 服务与流程服务共用同一个库，
 * 扫描已办结流程即可，流程模块不需要知道知识库的存在，耦合降到最低。
 * 幂等靠标题唯一（审批案例#P{流程编号}），重复扫描不会产生重复案例。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DecisionIngestService {

    // 案例里的时间统一展示到分钟：秒对「多久办完」没有意义，也避免同一时刻出现两种写法
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    // 标题固定以「审批案例#P{流程编号}」开头：知识库按标题唯一去重，同一流程重复扫描不会入库两次
    private static final String TITLE_PREFIX = "审批案例#P";
    // 知识库分类，前端按该分类筛出审批案例
    private static final String CATEGORY = "审批案例";
    /** 单次扫描最多处理 20 条，避免启动瞬间把分块与向量化压满 */
    private static final int BATCH = 20;
    /** 只回灌近 90 天的流程：太久远的口径可能已经变了，进知识库反而误导 */
    private static final int LOOKBACK_DAYS = 90;
    // 正文超过 8000 字就截断：再长会超出分块与向量化的合理长度，检索精度反而下降
    private static final int MAX_CONTENT = 8000;

    /** 直接查库：读近 90 天的流程审批结论作为回灌来源 */
    private final JdbcTemplate jdbc;
    /** 知识库服务：把审批结论按文档+分块写入制度知识库，供后续问答检索 */
    private final AiKnowledgeService knowledgeService;

    /**
     * 定时增量回灌。默认每 10 分钟扫一次，可通过 {@code oa.ai.decision-ingest-interval} 调整。
     * 首次扫描延迟 2 分钟，等应用完全就绪。
     */
    @Scheduled(fixedDelayString = "${oa.ai.decision-ingest-interval:600000}", initialDelay = 120_000)
    public void scheduledIngest() {
        try {
            // 系统设置里可关闭回灌（ai.decision.ingestEnabled=false），关闭时本轮直接跳过
            if (!enabled()) return;
            Map<String, Object> result = ingestRecent();
            Object ingested = result.get("ingested");
            // 只有真的新增了案例才打日志：每 10 分钟扫一次，0 新增不刷屏
            if (ingested instanceof Number number && number.intValue() > 0) {
                log.info("审批结论回灌完成：新增 {} 条，跳过 {} 条", ingested, result.get("skipped"));
            }
        } catch (Exception exception) {
            // 回灌是增强能力，失败不能影响主服务，只记日志等下一轮
            log.warn("审批结论定时回灌失败：{}", Objects.toString(exception.getMessage(), "未知错误"));
        }
    }

    /** 手动触发一轮增量回灌，供管理端或联调使用 */
    public Map<String, Object> ingestRecent() {
        // 扫已办结流程：status_key '3' 已通过、'4' 已驳回、'5' 已完成、'21' 旧版通过、'22' 旧版驳回；
        // review_flow 为空说明没走过审批节点，也提炼不出「怎么判的」；
        // 两个 ? 依次是 LOOKBACK_DAYS（90）与 BATCH（20），按办结时间倒序取最近的一批
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT process_id FROM aoa_process "
                        + "WHERE status_key IN ('3','4','5','21','22') AND review_flow IS NOT NULL "
                        + "AND JSON_LENGTH(review_flow) > 0 "
                        + "AND COALESCE(end_time, apply_time) >= DATE_SUB(NOW(), INTERVAL ? DAY) "
                        + "ORDER BY COALESCE(end_time, apply_time) DESC LIMIT ?",
                LOOKBACK_DAYS, BATCH);

        int ingested = 0;
        int skipped = 0;
        List<Long> failed = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Long processId = toLong(row.get("process_id"));
            if (processId == null) continue;
            // 单条失败只记入 failed 不中断整批：一条脏数据不该让其余案例都进不了知识库
            try {
                Map<String, Object> one = ingest(processId);
                // ingest 返回 skipped=true 表示该流程已有案例（标题唯一命中），计入跳过数，否则算新增
                if (Boolean.TRUE.equals(one.get("skipped"))) skipped++;
                else ingested++;
            } catch (Exception exception) {
                failed.add(processId);
                log.debug("审批案例回灌失败 processId={}", processId, exception);
            }
        }
        // 返回四个计数：扫描数、新入库数、已存在跳过数、失败流程编号，管理端据此排查
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("scanned", rows.size());
        result.put("ingested", ingested);
        result.put("skipped", skipped);
        result.put("failed", failed);
        return result;
    }

    /** 单条回灌：读流程 + 审批轨迹 → 组织成结构化案例文本 → 写入知识库并向量化 */
    public Map<String, Object> ingest(Long processId) {
        Map<String, Object> row;
        try {
            // 一次取齐案例需要的字段：流程本身（类型/名称/金额/时长/表单/轨迹）以及
            // 申请人姓名（LEFT JOIN aoa_user，用户被删也能回灌）和部门名（LEFT JOIN aoa_dept）；
            // ? 是 processId，用 queryForMap 只取一条，查不到会抛异常
            row = jdbc.queryForMap(
                    "SELECT p.process_id, p.process_type, p.process_name, p.apply_time, p.end_time, "
                            + "p.status_key, p.days, p.hours, p.total_money, p.form_json, p.review_flow, "
                            + "p.manager_advice, p.personnel_advice, p.leader_advice, p.financial_advice, "
                            + "u.user_realname, u.user_name, d.dept_name "
                            + "FROM aoa_process p "
                            + "LEFT JOIN aoa_user u ON u.user_id = p.user_id "
                            + "LEFT JOIN aoa_dept d ON d.dept_id = p.dept_id "
                            + "WHERE p.process_id = ?", processId);
        } catch (Exception exception) {
            throw new IllegalStateException("流程不存在：" + processId);
        }

        String typeName = ProcessNames.type(jdbc, Objects.toString(row.get("process_type"), ""));
        String processName = Objects.toString(row.get("process_name"), "未命名流程");
        // 申请人优先用真实姓名，没填就退回登录名，再没有记「未知」，避免案例里出现 null
        String applicant = Objects.toString(row.get("user_realname"), "");
        if (applicant.isBlank()) applicant = Objects.toString(row.get("user_name"), "未知");
        String deptName = Objects.toString(row.get("dept_name"), "");
        String statusName = ProcessNames.status(jdbc, row.get("status_key"));

        JSONArray flow = flow(row.get("review_flow"));
        // 没有审批轨迹就没有「各节点怎么判」的信息，直接跳过，避免写出一条空案例
        if (flow.isEmpty()) throw new IllegalStateException("该流程没有审批轨迹，不回灌");

        String title = TITLE_PREFIX + processId + " " + typeName + " - " + processName;
        // 知识库标题字段上限 200，超长流程名先截断，防止入库失败
        if (title.length() > 200) title = title.substring(0, 200);
        String content = buildContent(row, typeName, statusName, applicant, deptName, flow);
        // createBy 传 null：后台回灌没有发起用户，案例不归属到个人
        Map<String, Object> result = knowledgeService.ingestInternal(title, CATEGORY, content, null);
        result.put("processId", processId);
        return result;
    }

    // ==================== 文本组织 ====================

    /**
     * 案例文本按「申请信息 / 审批过程 / 审批结论 / 判断依据」四段组织。
     * 这样切块后每段都能独立命中：问金额只命中申请信息，问处理口径命中结论与依据。
     */
    private String buildContent(Map<String, Object> row, String typeName, String statusName,
                                String applicant, String deptName, JSONArray flow) {
        StringBuilder builder = new StringBuilder();
        builder.append("审批案例：").append(typeName).append(" - ")
                .append(Objects.toString(row.get("process_name"), "")).append("\n\n");

        builder.append("【申请信息】\n");
        builder.append("- 流程类型：").append(typeName).append('\n');
        builder.append("- 申请人：").append(applicant);
        if (!deptName.isBlank()) builder.append("（").append(deptName).append("）");
        builder.append('\n');
        builder.append("- 申请时间：").append(format(row.get("apply_time"))).append('\n');
        Object days = row.get("days");
        if (days instanceof Number number && number.doubleValue() > 0) {
            builder.append("- 申请时长：").append(trimNumber(number.doubleValue())).append(" 天\n");
        }
        Object hours = row.get("hours");
        if (hours instanceof Number number && number.doubleValue() > 0) {
            builder.append("- 申请小时数：").append(trimNumber(number.doubleValue())).append(" 小时\n");
        }
        Object money = row.get("total_money");
        if (money instanceof Number number && number.doubleValue() > 0) {
            builder.append("- 涉及金额：").append(trimNumber(number.doubleValue())).append(" 元\n");
        }
        String form = Objects.toString(row.get("form_json"), "");
        // 表单 JSON 可能带附件清单等长文本，只截前 600 字讲清事由即可
        if (!form.isBlank()) {
            builder.append("- 申请事由与表单：").append(clip(form, 600)).append('\n');
        }

        builder.append("\n【审批过程】\n");
        int index = 1;
        LocalDateTime first = null;
        LocalDateTime last = null;
        boolean rejected = false;
        // 每个节点至少输出「阶段：通过/驳回 + 意见 + 时间」，没有阶段名就用序号兜底
        for (int i = 0; i < flow.size(); i++) {
            JSONObject node = flow.getJSONObject(i);
            String stage = firstNonBlank(node.getString("stage"), node.getString("node"), "审批节点" + (i + 1));
            String advice = firstNonBlank(node.getString("advice"), node.getString("content"));
            String result = node.getString("status");
            if (ProcessNames.flowRejected(result)) rejected = true;
            String time = node.getString("time");
            LocalDateTime parsed = parseTime(time);
            // 记录首末节点时间，后面用它算整个流程的审批用时
            if (parsed != null) {
                if (first == null) first = parsed;
                last = parsed;
            }
            builder.append(index++).append(". ").append(stage);
            String who = userNames(node.get("userId"));
            if (!who.isBlank()) builder.append("（").append(who).append("）");
            // 节点结论二选一：命中驳回关键字写「驳回」，其余都按「通过」
            builder.append("：").append(ProcessNames.flowRejected(result) ? "驳回" : "通过");
            if (!advice.isBlank()) builder.append("，意见：").append(clip(advice, 120));
            if (time != null && !time.isBlank()) builder.append("，").append(clip(time, 19));
            builder.append('\n');
        }

        // 结论段固定写最终状态和节点数；只有首末节点时间都取到且后一个更晚时才计算总用时
        builder.append("\n【审批结论】\n");
        builder.append("最终结果：").append(statusName).append("。共经 ").append(flow.size()).append(" 个审批节点");
        if (first != null && last != null && last.isAfter(first)) {
            // 首末节点跨天也能算：Duration 按绝对时间差计算，不受日期边界影响
            long minutes = Duration.between(first, last).toMinutes();
            builder.append("，自首个节点至最后一个节点用时 ").append(formatMinutes(minutes));
        }
        builder.append("。\n");

        builder.append("\n【判断依据】\n");
        for (String clue : clues(row, rejected, flow.size())) {
            builder.append("- ").append(clue).append('\n');
        }

        String text = builder.toString();
        // 超长案例截到上限：控制单篇长度，避免分块过多、检索时挤占上下文
        return text.length() > MAX_CONTENT ? text.substring(0, MAX_CONTENT) : text;
    }

    /**
     * 判断依据只从确定性事实推导，不让模型补充：
     * 金额是否过大、时长是否超常、是否有驳回、审批链路长短。
     * 这些是案例复用时最常被检索到的特征。
     */
    private List<String> clues(Map<String, Object> row, boolean rejected, int nodeCount) {
        List<String> clues = new ArrayList<>();
        Object money = row.get("total_money");
        if (money instanceof Number number && number.doubleValue() > 0) {
            // 5 万元是财务制度的大额线，异常检测模块也用这个数
            clues.add(number.doubleValue() > 50000
                    ? "金额 " + trimNumber(number.doubleValue()) + " 元，属于大额申请，按制度需财务与上级双重审核"
                    : "金额 " + trimNumber(number.doubleValue()) + " 元，属于常规额度");
        }
        Object days = row.get("days");
        if (days instanceof Number number) {
            // 超过 10 天按长假看待：审批尺度通常比一两天的事假更严
            if (number.doubleValue() > 10) clues.add("申请时长 " + trimNumber(number.doubleValue()) + " 天，超出常规审批尺度");
            else if (number.doubleValue() > 0) clues.add("申请时长 " + trimNumber(number.doubleValue()) + " 天，在常规范围内");
        }
        // 驳回与否决定案例的参考口径：出现过驳回的先例，后续同类申请更容易被追问「当时为什么被退」
        clues.add(rejected ? "审批过程中出现过驳回意见，说明材料或事由曾被要求补充" : "各节点意见均为同意，未出现驳回");
        // 3 个节点以上算多级审批，链路越长越容易在中间卡住
        clues.add(nodeCount >= 3 ? "审批链路涉及 " + nodeCount + " 个节点，属于多级审批" : "审批链路较短，仅 " + nodeCount + " 个节点");
        return clues;
    }

    // ==================== 数据读取与格式化 ====================

    /** 读系统设置决定是否开启回灌；设置缺失或读库失败时默认开启，避免配置问题让功能悄悄停掉。 */
    private boolean enabled() {
        try {
            // 设置键 ai.decision.ingestEnabled：只有明确写 false 才关闭，其他值都按开启处理
            List<String> values = jdbc.queryForList(
                    "SELECT setting_value FROM aoa_system_setting WHERE setting_key='ai.decision.ingestEnabled'",
                    String.class);
            return values.isEmpty() || !"false".equalsIgnoreCase(values.get(0).trim());
        } catch (Exception exception) {
            // 设置表读失败按「开启」兜底：回灌是增强能力，不能因为一次查库失败就永久停掉
            return true;
        }
    }

    /** 审批人姓名：从 aoa_user 查真实姓名，查不到就留空，不编造 */
    private String userNames(Object raw) {
        Long userId = toLong(raw);
        if (userId == null) return "";
        try {
            // 查 aoa_user：? 是 user_id（主键），最多一条；查不到就返回空串，不编造姓名
            List<String> names = jdbc.queryForList(
                    "SELECT user_realname FROM aoa_user WHERE user_id=?", String.class, userId);
            return names.isEmpty() ? "" : Objects.toString(names.get(0), "");
        } catch (Exception exception) {
            return "";
        }
    }

    /** review_flow 字段可能是 JSON 字符串也可能是 JSON 类型，统一转成数组 */
    private JSONArray flow(Object raw) {
        if (raw == null) return new JSONArray();
        // 类型已是 JSONArray 就复用，其余按字符串解析；解析失败退回空数组，调用方按「没有轨迹」跳过
        try {
            if (raw instanceof JSONArray array) return array;
            JSONArray parsed = JSON.parseArray(raw.toString());
            return parsed == null ? new JSONArray() : parsed;
        } catch (Exception exception) {
            return new JSONArray();
        }
    }

    /**
     * 解析审批轨迹里的时间串，兼容「yyyy-MM-dd HH:mm:ss」「yyyy-MM-dd HH:mm」和 ISO 的 T 分隔写法。
     * 解析不出来返回 null，由调用方跳过该节点的时间，不因为一条脏时间丢掉整条案例。
     */
    private LocalDateTime parseTime(String text) {
        if (text == null || text.isBlank()) return null;
        try {
            // 只有到分钟（16 位）的时间串补上 :00 再按 LocalDateTime 解析
            return LocalDateTime.parse(text.replace(' ', 'T').length() == 16
                    ? text.replace(' ', 'T') + ":00" : text.replace(' ', 'T'));
        } catch (Exception exception) {
            return null;
        }
    }

    /** 把 Timestamp/LocalDateTime/Date 统一成 yyyy-MM-dd HH:mm；Date 按服务器默认时区换算。 */
    private String format(Object value) {
        // 三种时间形态分别处理：Timestamp 和 LocalDateTime 已是本地时间，Date 要按系统时区换算后再格式化
        if (value == null) return "";
        if (value instanceof java.sql.Timestamp timestamp) return timestamp.toLocalDateTime().format(TIME);
        if (value instanceof LocalDateTime local) return local.format(TIME);
        if (value instanceof java.util.Date date) {
            return LocalDateTime.ofInstant(date.toInstant(), java.time.ZoneId.systemDefault()).format(TIME);
        }
        return clip(value.toString(), 19);
    }

    /** 分钟数转成人能读的时长：不足 1 小时直接说分钟，不足 1 天说小时，否则说天；小时和天保留 1 位小数。 */
    private String formatMinutes(long minutes) {
        if (minutes < 60) return minutes + " 分钟";
        // 1440 是一天的分钟数；先按 6 分钟一格（0.1 小时）四舍五入，再除以 10 得到小时
        if (minutes < 1440) return trimNumber(Math.round(minutes / 6.0) / 10.0) + " 小时";
        // 144 分钟正好是 0.1 天，同样先取整到 0.1 天再输出
        return trimNumber(Math.round(minutes / 144.0) / 10.0) + " 天";
    }

    /** 去掉多余小数：整数直接输出，非整数四舍五入到两位，避免 3.333333 这类数字进案例文本。 */
    private String trimNumber(double value) {
        // Math.rint 取最接近的整数，与自身相等说明本来就是整数（去掉 .0）；否则四舍五入保留两位小数
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(Math.round(value * 100) / 100.0);
    }

    /** 截断长文本到 max 个字符并补省略号；null 按空串处理，用于控制案例里表单和意见的展示长度。 */
    private String clip(String value, int max) {
        if (value == null) return "";
        String text = value.trim();
        return text.length() > max ? text.substring(0, max) + "…" : text;
    }

    /** 按顺序返回第一个非空白字符串；全为空时返回空串，用于节点阶段名、审批意见的多字段兼容。 */
    private String firstNonBlank(String... values) {
        for (String value : values) if (value != null && !value.isBlank()) return value;
        return "";
    }

    /** 把数据库里的数字或字符串编号转成 Long；null、空串或非数字返回 null，由调用方决定跳过。 */
    private Long toLong(Object value) {
        try { return value == null ? null : Long.parseLong(String.valueOf(value).trim()); }
        catch (Exception exception) { return null; }
    }
}
