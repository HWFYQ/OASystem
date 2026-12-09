package com.oacloud.ai.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.oacloud.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * 创新点3·执行 Trace 回放：把模型调用、工具执行、人工确认、产物生成
 * 串成一条时间轴，点开像看"操作录像"。
 */
@Service
@RequiredArgsConstructor
public class AiExecutionTraceService {

    /** 直接读写 aoa_ai_execution_trace，回放时再补查 execution/action/artifact 三张表 */
    private final JdbcTemplate jdbc;
    /** 序列化：detail 字段以 JSON 存库，回放时解析成 detailObj 给前端渲染 */
    private final ObjectMapper mapper;

    /** 追加一条执行轨迹，把模型调用、工具执行、人工确认或产物生成写进 aoa_ai_execution_trace。 */
    public void add(String executionId, Long userId, int seq, String phase, String title, Object detail, long durationMs, String model) {
        try {
            // ? 依次是 execution_id、user_id、seq、phase、title、detail、duration_ms、model；
            // seq 是时间轴顺序号，phase 标记阶段（如 PLAYBOOK/MODEL/CONFIRM/EXECUTE/ARTIFACT/END）
            jdbc.update("INSERT INTO aoa_ai_execution_trace(execution_id,user_id,seq,phase,title,detail,duration_ms,model) "
                            + "VALUES(?,?,?,?,?,?,?,?)",
                    // title 最多 200 字、model 最多 80 字，与表字段长度对齐；detail 任意对象先转 JSON
                    executionId, userId, seq, phase, clip(title, 200), toJson(detail), durationMs, clip(model, 80));
        } catch (Exception e) {
            // Trace 只用于回放，不应影响主流程
        }
    }

    /** 单条执行的时间轴；额外把 execution/action/artifact 三表已有记录补进去，保证历史执行也能回放 */
    public Map<String, Object> timeline(Long userId, String executionId) {
        // 先按 execution_id + user_id 查执行主表，同时校验归属，查不到就报不存在
        Map<String, Object> exec = jdbc.queryForList(
                "SELECT execution_id,user_id,input_content FROM aoa_ai_execution WHERE execution_id=? AND user_id=?",
                executionId, userId).stream().findFirst().orElseThrow(() -> new BusinessException("执行记录不存在")); // 只取第一条；空结果说明无此执行或不属于该用户，抛业务异常
        List<Map<String, Object>> items = new ArrayList<>();
        // 轨迹按 seq 升序，还原时间轴顺序
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT seq,phase,title,detail,duration_ms,model,create_time FROM aoa_ai_execution_trace "
                        + "WHERE execution_id=? ORDER BY seq", executionId)) {
            Map<String, Object> item = new LinkedHashMap<>(row);
            // detail 在库里是 JSON 字符串，回放时解析成 detailObj 给前端直接渲染
            item.put("detailObj", parse(row.get("detail")));
            items.add(item);
        }
        if (items.isEmpty()) {
            // 兼容旧执行：从已有三张表倒推出一条精简时间轴
            // 第一条固定「用户提交任务」，来源是执行表的 input_content
            Map<String, Object> first = new LinkedHashMap<>();
            first.put("seq", 1); first.put("phase", "START"); first.put("title", "用户提交任务");
            first.put("detailObj", Map.of("input", Objects.toString(exec.get("input_content"), "")));
            first.put("createTime", "");
            items.add(first);
            // seq 1 已被提交任务占用，动作和产物从 2 开始递增
            int seq = 2;
            for (Map<String, Object> row : jdbc.queryForList(
                    "SELECT tool_name,args_json,status,result_text,create_time FROM aoa_ai_execution_action "
                            + "WHERE execution_id=? ORDER BY create_time", executionId)) {
                // 动作表每行是一次工具调用/人工确认，phase 统一标 CONFIRM
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("seq", seq++); item.put("phase", "CONFIRM");
                item.put("title", "动作：" + row.get("tool_name"));
                item.put("detailObj", Map.of("args", parse(row.get("args_json")), "status", row.get("status")));
                item.put("createTime", row.get("create_time"));
                items.add(item);
            }
            for (Map<String, Object> row : jdbc.queryForList(
                    "SELECT file_name,media_type,create_time FROM aoa_ai_artifact WHERE execution_id=? ORDER BY create_time", executionId)) {
                // 产物表补上生成的文件，phase 标 ARTIFACT
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("seq", seq++); item.put("phase", "ARTIFACT");
                item.put("title", "生成产物：" + row.get("file_name"));
                item.put("detailObj", Map.of("mediaType", row.get("media_type")));
                item.put("createTime", row.get("create_time"));
                items.add(item);
            }
        }
        // 三个键：executionId 执行编号、items 时间轴条目、total 条目数（旧执行用补出来的条目数）
        return Map.of("executionId", executionId, "items", items, "total", items.size());
    }

    /** 某用户最近的回放入口列表 */
    public Map<String, Object> recent(Long userId, int limit) {
        // limit 限制在 1-30，防止前端传超大值拖慢查询
        int size = Math.max(1, Math.min(limit, 30));
        List<Map<String, Object>> rows = jdbc.queryForList(
                // 列别名把下划线字段转成前端用的驼峰：executionId/input/createTime；
                // 子查询 traceCount 统计这次执行有多少条轨迹，列表上直接显示条数
                "SELECT e.execution_id AS executionId,e.mode,e.status,e.input_content AS input,e.create_time AS createTime,"
                        + "(SELECT COUNT(*) FROM aoa_ai_execution_trace t WHERE t.execution_id=e.execution_id) AS traceCount "
                        // 按创建时间倒序，最近执行的排最前；LIMIT 后拼的是上面夹取过的 int
                        + "FROM aoa_ai_execution e WHERE e.user_id=? ORDER BY e.create_time DESC LIMIT " + size, userId);
        return Map.of("items", rows);
    }

    /** 把库里的 JSON 文本还原成对象；解析失败原样返回字符串，保证回放不中断。 */
    private Object parse(Object raw) {
        if (raw == null) return Map.of();
        try { return mapper.readValue(String.valueOf(raw), new TypeReference<Object>() {}); }
        catch (Exception e) { return Objects.toString(raw, ""); }
    }

    /** 把任意对象序列化成 JSON 写库；null 存成 {}，序列化失败也退化成 {}。 */
    private String toJson(Object value) {
        try { return mapper.writeValueAsString(value == null ? Map.of() : value); } catch (Exception e) { return "{}"; }
    }

    /** 按字符数截断文本，防止超长标题/模型名撑爆库表字段。 */
    private static String clip(String text, int max) {
        return text == null ? "" : (text.length() > max ? text.substring(0, max) : text);
    }
}
