package com.oacloud.ai.service;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 审批摘要 + 风险预警。
 *
 * <p><b>审批摘要</b>：给审批人一段话讲清「谁申请了什么、多少钱、多久、卡在哪」，
 * 不用逐字读表单。</p>
 *
 * <p><b>风险预警</b>：结合流程本身与该申请人近期同类申请，提示异常
 * （金额突增、频繁请假、临近截止时间、反复驳回等），辅助审批人判断。</p>
 *
 * <p>数据来源：直接读 aoa_process（AI 服务与流程服务共用同一个库），
 * 前端只需传 processId。AI 只读不写。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiProcessInsightService {

    /** 一次性文本生成：给审批人写摘要/给出预审意见 */
    private final AiCompletionService completionService;
    /** 权限校验：按 process:review 校验，只有能审批的人才看得到摘要 */
    private final PermissionGuard permissionGuard;
    /** 直接查库：读流程主表、审批轨迹与表单内容 */
    private final JdbcTemplate jdbcTemplate;

    // ==================== 审批摘要 ====================

    /** 为审批人生成流程摘要：读流程主表 → 拼提示词 → 调模型 → 解析并归一成前端要的字段。 */
    public Map<String, Object> summary(Long userId, Long processId) {
        // ai:process:summary 是审批摘要专用权限：没有审批相关权限的人拿不到摘要，避免越权看他人流程
        permissionGuard.require(userId, "ai:process:summary");
        ProcessBrief brief = loadBrief(processId);

        // 系统提示词限定「只陈述事实、不臆测」，避免模型替申请人说好话或补不存在的细节
        String system = "你是企业OA系统的审批助理。请为审批人生成一份简短的流程摘要，"
                + "客观陈述事实，不替申请人辩解，不臆测未写明的信息。"
                + "只输出JSON本身，不要解释，不要使用代码块标记。";
        // 用户提示词把流程字段拼成清单，并要求固定的 JSON 结构：摘要、要点、建议、理由
        String user = "流程信息：\n" + brief.toPrompt() + "\n"
                + "请输出JSON：{\"summary\":\"不超过120字的摘要\",\"keyPoints\":[\"要点1\",\"要点2\"],"
                + "\"suggestion\":\"pass|reject|need_more_info\",\"suggestionReason\":\"一句话理由\"}";

        // 只统计这次模型调用的耗时，用于前端展示，不影响任何业务判断
        long startedAt = System.currentTimeMillis();
        // 同步调用配置里的默认模型：输入已是纯文本，不传业务表/库连接，模型看不到额外数据
        String raw = completionService.complete(system, user);
        // 模型输出可能带代码块或前后解释，交给 parseObject 截取并在解析失败时统一报错
        JSONObject parsed = parseObject(raw);

        Map<String, Object> result = new LinkedHashMap<>();
        // 键 processId：回传前端，确认摘要对应哪条流程
        result.put("processId", processId);
        // 流程名、类型、申请人直接取库里的真实值，只有摘要相关的四个字段来自模型
        result.put("processName", brief.processName);
        result.put("processType", brief.processType);
        result.put("applicant", brief.applicant);
        // 键 summary：模型生成的一句话摘要，缺失时给空串让前端显示占位而不是 null
        result.put("summary", text(parsed.get("summary")));
        // 键 keyPoints：模型给的要点数组，空白项会被 toStringList 丢掉
        result.put("keyPoints", toStringList(parsed.get("keyPoints")));
        // 键 suggestion：审批建议，只认 pass/reject/need_more_info，其它值归一成 need_more_info
        result.put("suggestion", normalizeSuggestion(parsed.get("suggestion")));
        // 键 suggestionReason：建议理由，前端跟在建议后面展示
        result.put("suggestionReason", text(parsed.get("suggestionReason")));
        // 键 durationMs：本次模型调用耗时（毫秒），供页面展示响应速度
        result.put("durationMs", System.currentTimeMillis() - startedAt);
        return result;
    }

    // ==================== 风险预警 ====================

    /** 流程风险洞察：规则风险打底 + 模型结合近 90 天同类申请补充，输出风险清单和 0-100 的风险分。 */
    public Map<String, Object> risk(Long userId, Long processId) {
        // ai:process:risk 是风险洞察专用权限，与摘要权限分开授予
        permissionGuard.require(userId, "ai:process:risk");
        ProcessBrief brief = loadBrief(processId);
        // 历史申请用于判断金额是否突增、请假是否频繁，查询失败时返回空列表，不影响本次规则判断
        List<Map<String, Object>> history = loadRecentHistory(brief);

        // 规则先算：这类信号是确定性的，不依赖模型
        List<Map<String, Object>> risks = new ArrayList<>();
        risks.addAll(ruleRisks(brief, history));

        String system = "你是企业OA系统的风控助手。请基于流程内容与申请人历史同类申请，"
                + "指出可能存在的合规或业务风险。没有发现风险时返回空列表，不要为了凑数编造风险。"
                + "只输出JSON本身，不要解释，不要使用代码块标记。";
        // 要求模型只返回 risks 数组和 riskScore，风险条目结构由后端再归一，防止字段缺失或少写等级
        // 历史条数直接写进提示词，让模型知道样本量，避免只凭一两条历史就下结论
        String user = "当前流程：\n" + brief.toPrompt() + "\n"
                + "该申请人近90天同类申请（共" + history.size() + "条）：\n" + historyPrompt(history) + "\n"
                + "请输出JSON：{\"risks\":[{\"level\":\"high|medium|low\",\"title\":\"风险标题\",\"detail\":\"具体说明\",\"suggestion\":\"处理建议\"}],"
                + "\"riskScore\":0}";

        // 计时只用于前端展示，不影响风险判断
        long startedAt = System.currentTimeMillis();
        // 第二次模型调用：规则风险不再重复塞进提示词，只让模型补充规则覆盖不到的语义风险
        String raw = completionService.complete(system, user);
        JSONObject parsed = parseObject(raw);
        // 规则风险已在列表里，这里把模型补充的风险追加进去，前端按 source=rule/ai 区分来源
        risks.addAll(toRiskList(parsed.get("risks")));

        int score = 0;
        Object rawScore = parsed.get("riskScore");
        if (rawScore != null) {
            // 风险分限定在 0-100：模型偶尔给出越界值或非数字，越界截断、非数字回落 0
            // Math.min(100, x) 先把上限压到 100，Math.max(0, ...) 再把下限抬到 0，形成夹取
            try { score = Math.max(0, Math.min(100, Integer.parseInt(String.valueOf(rawScore).trim()))); }
            catch (Exception ignored) { score = 0; }
        }
        // 有 high 风险时至少 60 分，避免模型给低分误导审批人
        // 这条下限只抬高分数，不会把已有高分拉低
        // anyMatch：只要有一条风险 level 是 high 就返回 true（命中即短路，不必扫完全部）
        boolean hasHigh = risks.stream().anyMatch(r -> "high".equals(String.valueOf(r.get("level"))));
        if (hasHigh && score < 60) score = 60;

        Map<String, Object> result = new LinkedHashMap<>();
        // 键 processId：本次分析的流程编号
        result.put("processId", processId);
        // 键 processName：流程名称，取自 aoa_process，不是模型生成
        result.put("processName", brief.processName);
        // 键 riskCount：规则 + 模型合并后的风险条数，前端用于显示「共 N 条风险」
        result.put("riskCount", risks.size());
        // 键 riskScore：0-100 的风险分，越高越需要人工复核
        result.put("riskScore", score);
        // 等级按分数分档：>=60 高、>=30 中、其余低，前端直接按这个值显示颜色
        result.put("level", score >= 60 ? "high" : (score >= 30 ? "medium" : "low"));
        // 键 risks：风险明细数组，每条带 source=rule/ai 标明来源
        result.put("risks", risks);
        // 键 historyCount：参与对比的近 90 天同类申请条数，样本太少时提示前端谨慎参考
        result.put("historyCount", history.size());
        // 键 durationMs：整次风险分析（含查历史 + 模型调用）的耗时
        result.put("durationMs", System.currentTimeMillis() - startedAt);
        return result;
    }

    // ==================== 数据读取 ====================

    /** 按流程编号读取流程主表，并带上申请人姓名和部门名；查不到就抛业务异常，前端提示流程不存在或无权查看。 */
    private ProcessBrief loadBrief(Long processId) {
        if (processId == null) throw new BusinessException("流程ID不能为空");
        Map<String, Object> row;
        try {
            // 从 aoa_process 取流程字段，LEFT JOIN aoa_user 取申请人姓名、aoa_dept 取部门名；
            // ? 只有一个，执行时填入 processId；LEFT JOIN 保证用户/部门被删时流程本身还能查到
            row = jdbcTemplate.queryForMap(
                    "SELECT p.process_id, p.process_type, p.process_name, p.user_id, p.dept_id, "
                            + "p.status_key, p.apply_time, p.days, p.hours, p.total_money, p.form_json, p.review_flow, "
                            + "u.user_realname, u.user_name, d.dept_name "
                            + "FROM aoa_process p "
                            + "LEFT JOIN aoa_user u ON u.user_id = p.user_id "
                            + "LEFT JOIN aoa_dept d ON d.dept_id = p.dept_id "
                            + "WHERE p.process_id = ?", processId);
        } catch (Exception e) {
            throw new BusinessException("流程不存在或无权查看");
        }
        return new ProcessBrief(row);
    }

    /** 申请人近 90 天同类申请，用于对比金额/频次是否异常 */
    private List<Map<String, Object>> loadRecentHistory(ProcessBrief brief) {
        try {
            // ? 依次是 userId、processType、当前 processId：排除本次流程，只取近 90 天同类申请，最多 20 条
            return jdbcTemplate.queryForList(
                    "SELECT process_id, process_name, status_key, apply_time, days, hours, total_money "
                            + "FROM aoa_process "
                            + "WHERE user_id = ? AND process_type = ? AND process_id <> ? "
                            + "AND apply_time >= DATE_SUB(NOW(), INTERVAL 90 DAY) "
                            + "ORDER BY apply_time DESC LIMIT 20",
                    brief.userId, brief.processType, brief.processId);
        } catch (Exception e) {
            log.warn("查询申请人历史流程失败 processId={}", brief.processId);
            // 历史查不到只影响「金额突增/频次」这类对比规则，流程本身的时长、大额规则仍照常执行
            return List.of();
        }
    }

    /** 确定性风险规则：报销金额突增/大额报销、请假频次偏高、单次时长偏长；不依赖模型，重启或换模型结果一致。 */
    private List<Map<String, Object>> ruleRisks(ProcessBrief brief, List<Map<String, Object>> history) {
        List<Map<String, Object>> risks = new ArrayList<>();

        // processType 是流程类型编码：bursement 即报销；金额为空或 <=0 时没有可比对金额，跳过整套金额规则
        // 金额突增与超大额是两条独立规则，同一笔报销可能同时命中，前端会显示两条风险
        if ("bursement".equals(brief.processType) && brief.totalMoney != null && brief.totalMoney > 0) {
            // 先算该申请人近 90 天同类报销的平均金额；历史里有 null 金额的先过滤，避免解析报错
            double avg = history.stream()
                    // 第一步：每条历史取出 total_money 列（可能是 BigDecimal、Integer 或 null）
                    .map(r -> r.get("total_money"))
                    // 第二步：丢掉没有金额的记录，后面的转换才不会抛异常
                    .filter(v -> v != null)
                    // 第三步：统一转成 double，才能参与 average() 求平均
                    .mapToDouble(v -> Double.parseDouble(String.valueOf(v)))
                    // 第四步：average() 求均值，一条都没有时为空 Optional，orElse(0D) 给 0
                    .average().orElse(0D);
            // 至少 3 条历史才有统计意义；本次超过均值 3 倍算金额突增，给 medium 提示人工核对
            if (history.size() >= 3 && avg > 0 && brief.totalMoney > avg * 3) {
                risks.add(risk("medium", "报销金额突增",
                        "本次金额 " + brief.totalMoney + " 元，明显高于该申请人近90天同类平均 " + String.format("%.2f", avg) + " 元",
                        "建议核对票据与事由是否匹配"));
            }
            // 50000 元（5 万）是公司大额报销线：超过通常要上级 + 财务双重审核并附合同/明细，直接判 high
            if (brief.totalMoney > 50000) {
                risks.add(risk("high", "大额报销",
                        "单笔金额超过 5 万元，通常需要上级与财务双重审核并附合同或明细",
                        "请确认附件齐全后再审批"));
            }
        }

        // 请假：近 90 天已有 5 条及以上同类申请，提示频次偏高（规则只给 low，最终由审批人判断）
        if ("holiday".equals(brief.processType) && history.size() >= 5) {
            risks.add(risk("low", "请假频次偏高",
                    "该申请人近90天已提交 " + history.size() + " 条请假申请",
                    "可结合考勤记录确认是否合理"));
        }

        // 通用时长规则：单次申请超过 10 天（请假/出差等）超出常规审批尺度，提醒确认是否已和分管领导沟通
        if (brief.days != null && brief.days > 10) {
            risks.add(risk("medium", "时长偏长",
                    "申请时长 " + brief.days + " 天，超过常规审批尺度",
                    "建议确认是否有分管领导前置沟通"));
        }
        return risks;
    }

    /** 组装一条规则风险，source=rule 便于前端/调用方和模型生成的风险区分开。 */
    private Map<String, Object> risk(String level, String title, String detail, String suggestion) {
        Map<String, Object> m = new LinkedHashMap<>();
        // 键 level：风险等级，规则里只会传 high/medium/low
        m.put("level", level);
        // 键 title：一句话风险标题，列表页直接展示
        m.put("title", title);
        // 键 detail：具体说明，写清本次金额/天数/历史条数等判断依据
        m.put("detail", detail);
        // 键 suggestion：给审批人的处理建议
        m.put("suggestion", suggestion);
        // 键 source：固定 rule，与模型生成的 ai 风险区分显示
        m.put("source", "rule");
        return m;
    }

    // ==================== 解析与工具 ====================

    /** 从模型输出里截取第一个 { 到最后一个 } 再解析成 JSON；解析失败把原始输出摘要抛给前端，属于降级终止。 */
    private JSONObject parseObject(String raw) {
        // 模型返回空说明这次调用没产出任何内容，没有可解析的主体，直接抛业务异常
        if (raw == null || raw.isBlank()) throw new BusinessException("模型未返回任何内容");
        // 模型常带 ```json 或前后解释，先按首尾花括号截出 JSON 主体，再交给 fastjson 解析
        String json = raw.trim();
        int start = json.indexOf('{');
        int end = json.lastIndexOf('}');
        if (start >= 0 && end > start) json = json.substring(start, end + 1);
        try {
            JSONObject obj = JSON.parseObject(json);
            if (obj == null) throw new BusinessException("解析结果为空");
            return obj;
        } catch (Exception e) {
            // 日志只留前 300 字，返回给用户的只留前 120 字，避免把整段模型输出塞进响应
            log.warn("AI 流程洞察结果不是合法 JSON：{}", raw.length() > 300 ? raw.substring(0, 300) : raw);
            throw new BusinessException("AI 返回内容无法解析，请重试。原始输出："
                    + (raw.length() > 120 ? raw.substring(0, 120) + "…" : raw));
        }
    }

    /** 把模型返回的 risks 数组归一成统一结构：等级只认 high/medium/low（其它降为 low），没有标题的条目直接丢弃。 */
    private List<Map<String, Object>> toRiskList(Object raw) {
        List<Map<String, Object>> list = new ArrayList<>();
        // 模型可能把 risks 包成对象或直接给 null，不是 JSONArray 就按「模型没补充风险」处理，不影响规则结果
        if (!(raw instanceof JSONArray arr)) return list;
        for (int i = 0; i < arr.size(); i++) {
            if (!(arr.get(i) instanceof JSONObject o)) continue;
            // 模型可能写中文等级或空值，统一转小写后按白名单校验，不在 high/medium/low 里就降为 low
            String level = text(o.get("level")).toLowerCase();
            if (!List.of("high", "medium", "low").contains(level)) level = "low";
            // 没有标题的风险对审批人没有可读性，直接丢弃，避免前端出现空白条目
            String title = text(o.get("title"));
            if (title.isBlank()) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            // 键 level：归一后的等级
            m.put("level", level);
            // 键 title：风险标题
            m.put("title", title);
            // 键 detail：模型给出的具体说明
            m.put("detail", text(o.get("detail")));
            // 键 suggestion：模型给出的处理建议
            m.put("suggestion", text(o.get("suggestion")));
            // 键 source：这条风险来自模型，与 rule 规则风险区分，前端可分开标注
            m.put("source", "ai");
            list.add(m);
        }
        return list;
    }

    /** 把模型的 keyPoints 数组转成字符串列表，空白项直接丢掉，防止前端出现空要点。 */
    private List<String> toStringList(Object raw) {
        List<String> out = new ArrayList<>();
        // 只认 JSONArray：模型若给单个字符串或 null，按「没有要点」处理，前端不渲染要点区块
        if (!(raw instanceof JSONArray arr)) return out;
        for (int i = 0; i < arr.size(); i++) {
            String s = text(arr.get(i));
            if (!s.isBlank()) out.add(s);
        }
        return out;
    }

    /** 审批建议只认 pass/reject/need_more_info 三个值，其它（含空值）一律按「需补充材料」处理。 */
    private String normalizeSuggestion(Object raw) {
        // 统一转小写再比对，兼容 Pass/PASS；空值或自造词走默认的 need_more_info，不把非法值透给前端
        String v = text(raw).toLowerCase();
        return List.of("pass", "reject", "need_more_info").contains(v) ? v : "need_more_info";
    }

    /** 把历史申请压成「序号. 时间 名称 金额/天数/状态」清单喂给模型；空值写「无」，避免拼出 null 误导模型。 */
    private String historyPrompt(List<Map<String, Object>> history) {
        if (history.isEmpty()) return "（无同类历史申请）";
        StringBuilder sb = new StringBuilder();
        int i = 1;
        // 编号从 1 开始只是为了提示词里好读，与前端条目序号无关
        // 状态用 status_key 原始编码，模型可据此判断历史申请是已通过还是被驳回
        for (Map<String, Object> h : history) {
            sb.append(i++).append(". ")
                    .append(h.get("apply_time")).append(" ")
                    .append(h.get("process_name")).append(" ")
                    .append("金额:").append(h.get("total_money") == null ? "无" : h.get("total_money"))
                    .append(" 天数:").append(h.get("days") == null ? "无" : h.get("days"))
                    .append(" 状态:").append(h.get("status_key"))
                    .append('\n');
        }
        return sb.toString();
    }

    /** 统一把可能为 null 的字段转成去空白字符串：所有拼接提示词、组装返回的地方都不直接碰 null。 */
    private String text(Object v) {
        return v == null ? "" : String.valueOf(v).trim();
    }

    /** 流程简介：只带 AI 需要的字段，敏感字段不进提示词 */
    private static class ProcessBrief {
        /** 流程主键 */
        Long processId;
        /** 流程类型编码（holiday/expense/...），决定审批要点 */
        String processType;
        /** 流程标题，提示词里用来指代这条流程 */
        String processName;
        /** 发起人用户ID */
        Long userId;
        /** 发起人姓名（优先实名，缺实名退回登录名） */
        String applicant;
        /** 发起人部门，用于判断跨部门审批 */
        String deptName;
        /** 状态编码，配合 ProcessNames 翻成中文与语义色 */
        Integer statusKey;
        /** 申请时间，原样保存 JDBC 返回类型 */
        Object applyTime;
        /** 已等待天数（由小时折算） */
        Double days;
        /** 已等待小时数，超时会打风险标记 */
        Double hours;
        /** 报销/合同类流程的金额，其它类型为 null */
        Double totalMoney;
        /** 表单原始 JSON，抽取"金额/天数/事由"等关键字段用 */

        String formJson;

        ProcessBrief(Map<String, Object> row) {
            // 流程主键：SQL 列 process_id
            processId = toLong(row.get("process_id"));
            // 流程类型编码：SQL 列 process_type
            processType = str(row.get("process_type"));
            // 流程标题：SQL 列 process_name
            processName = str(row.get("process_name"));
            // 发起人用户ID：SQL 列 user_id
            userId = toLong(row.get("user_id"));
            // 申请人优先取真实姓名 user_realname；没填实名时退回登录名 user_name，保证提示词里有人名
            String real = str(row.get("user_realname"));
            applicant = real.isBlank() ? str(row.get("user_name")) : real;
            deptName = str(row.get("dept_name"));
            statusKey = toInt(row.get("status_key"));
            applyTime = row.get("apply_time");
            // numeric 列可能以 BigDecimal/字符串返回，统一转 Double 后再参与金额、天数的阈值比较
            days = toDouble(row.get("days"));
            hours = toDouble(row.get("hours"));
            totalMoney = toDouble(row.get("total_money"));
            formJson = str(row.get("form_json"));
        }

        /** 把流程字段拼成提示词文本：金额/天数/小时为空时整行不输出，避免模型看到 null 后乱猜。 */
        String toPrompt() {
            StringBuilder sb = new StringBuilder();
            sb.append("- 流程名称：").append(processName).append('\n');
            sb.append("- 流程类型：").append(processType).append('\n');
            sb.append("- 申请人：").append(applicant);
            // 部门名为空时只写申请人，不输出空括号，避免模型把「（）」当成缺失信息
            if (!deptName.isBlank()) sb.append("（").append(deptName).append("）");
            sb.append('\n');
            sb.append("- 申请时间：").append(applyTime).append('\n');
            // 天数、小时、金额为空时整行不输出：宁可少给一行，也不让模型看到 null 自行推断
            if (days != null) sb.append("- 天数：").append(days).append('\n');
            if (hours != null) sb.append("- 小时数：").append(hours).append('\n');
            if (totalMoney != null) sb.append("- 金额：").append(totalMoney).append(" 元\n");
            // 三元两个分支：表单 JSON 为空写「（空）」，否则原样贴给模型
            sb.append("- 表单内容：").append(formJson == null || formJson.isBlank() ? "（空）" : formJson);
            return sb.toString();
        }

        // 数据库列可能返回 null、字符串或数字，下面几个方法统一转成需要类型；
        // 解析失败返回 null，由展示/规则判断空值，不能让一条脏数据把整个摘要接口打挂
        private static String str(Object v) { return v == null ? "" : String.valueOf(v); }
        private static Long toLong(Object v) {
            try { return v == null ? null : Long.parseLong(String.valueOf(v)); } catch (Exception e) { return null; }
        }
        /** 转 Integer（天数/次数这类整数字段）；空或非数字返回 null */
        private static Integer toInt(Object v) {
            try { return v == null ? null : Integer.parseInt(String.valueOf(v)); } catch (Exception e) { return null; }
        }
        /** 转 Double（金额/时长这类小数字段）；空或非数字返回 null */
        private static Double toDouble(Object v) {
            try { return v == null ? null : Double.parseDouble(String.valueOf(v)); } catch (Exception e) { return null; }
        }
    }
}
