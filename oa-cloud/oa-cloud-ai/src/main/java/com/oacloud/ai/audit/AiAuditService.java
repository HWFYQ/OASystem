package com.oacloud.ai.audit;

import com.alibaba.fastjson2.JSON;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;

/**
 * AI 工具调用审计落库。
 *
 * <p>oa-cloud-ai 与各业务服务共用同一个 MySQL 库，因此直接写 aoa_audit。
 * 审计失败只记录日志，不阻断主流程。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiAuditService {

    /** 直接写审计表 aoa_audit（与各业务服务共库，不经内部接口） */
    private final JdbcTemplate jdbcTemplate;

    /** 记录一次 AI 工具调用到 aoa_audit，管理员可在「系统管理 → 审计日志 → 筛选 AI工具箱」查看。 */
    public void logToolCall(Long userId, Long conversationId, String model, Map<String, Object> trace) {
        if (trace == null) return;
        // 取出工具名和展示名，拼成审计列表里能直接看懂的标题
        String toolName = String.valueOf(trace.getOrDefault("name", ""));
        String label = String.valueOf(trace.getOrDefault("label", toolName));
        String title = "AI工具调用：" + label;
        /* 调用 Map.of 组装键值对（左边是键，右边是值），这里还不是 JSON，下一行才转成 JSON 字符串。 */
        Map<String, Object> extra = Map.of(
                // 键 conversationId：哪一次对话。值为空时不能直接放 null，Map.of 不允许 null，所以改成空串
                "conversationId", conversationId != null ? conversationId : "",
                // 键 toolName：工具英文名。trace 是上游传来的 Map，getOrDefault 表示没有这个键时用后面的默认值
                "toolName", trace.getOrDefault("name", ""),
                // 键 toolLabel：工具中文展示名，没有就用空串
                "toolLabel", trace.getOrDefault("label", ""),
                // 键 args：调用这个工具时传入的参数
                "args", trace.getOrDefault("args", ""),
                // 键 success：这次调用是否成功，轨迹里没有就默认 false
                "success", trace.getOrDefault("success", false),
                // 键 summary：结果摘要
                "summary", trace.getOrDefault("summary", ""),
                // 键 durationMs：耗时，单位毫秒，没有就记 0
                "durationMs", trace.getOrDefault("durationMs", 0),
                // 键 model：使用的模型名，同样不能放 null，没有就记空串
                "model", model != null ? model : ""
        );
        // 把上面的 Map 转成 JSON 文本，例如 {"toolName":"xxx","success":true}
        String extraJson = JSON.toJSONString(extra);
        // trace 里的 success 可能是布尔以外的类型，只有明确为 true 才记成功
        boolean success = Boolean.TRUE.equals(trace.get("success"));
        // 七个参数依次是：审计模型（管理员筛选用的分类）、接口路径、用户、标题、是否成功、extra JSON、日志标识
        insert("AI工具箱", "/api/ai/chat", userId, title, success, extraJson, toolName);
    }

    /** 记录一次智能体任务执行，管理员可按模型「AI智能体」筛选。 */
    public void logAgentRun(Long userId, String goal, String model, boolean success, Map<String, Object> extra) {
        // 目标原文可能很长，标题只保留前 40 个字符，避免审计列表被撑开
        String brief = goal == null ? "" : (goal.length() > 40 ? goal.substring(0, 40) + "…" : goal);
        String title = "AI智能体执行：" + brief;
        insert("AI智能体", "/api/ai/agent/run", userId, title, success,
                JSON.toJSONString(extra), "agent-run");
    }

    /** 把一条审计写入 aoa_audit，失败只记日志，不中断 AI 主流程。 */
    private void insert(String model, String url, Long userId, String title,
                        boolean success, String extraJson, String logKey) {
        // 操作人姓名和客户端信息不在调用方传入，落库前按用户和当前请求补齐
        String userName = queryUserName(userId);
        ClientInfo client = resolveClientInfo();
        try {
            // 类型固定为操作日志；status 用 1/0 表示成败，create_time 取数据库当前时间
            jdbcTemplate.update(
                    "INSERT INTO aoa_audit (audit_type, user_id, user_name, title, model, url, ip, browser, device_type, status, extra, create_time) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW())",
                    "OPERATION", userId, userName, title, model, url,
                    client.ip, client.browser, client.deviceType,
                    success ? 1 : 0, extraJson
            );
        } catch (Exception exception) {
            log.warn("AI 审计落库失败 userId={} key={}", userId, logKey, exception);
            // 审计失败不能影响 AI 主流程
        }
    }

    /** 按用户编号查姓名；用户被删或查库失败时返回空串，避免审计把主流程带崩。 */
    private String queryUserName(Long userId) {
        // 没有用户编号就没法查，直接返回空串
        if (userId == null) return "";
        try {
            // queryForObject 按 SQL 只查一条：从 aoa_user 表取出 user_name
            // ? 是占位符，执行时用最后的 userId 填进去；String.class 表示结果要转成字符串
            String name = jdbcTemplate.queryForObject(
                    "SELECT user_name FROM aoa_user WHERE user_id = ?", String.class, userId);
            // 库里姓名本身可能是 null，这里统一改成空串再返回
            return name != null ? name : "";
        } catch (Exception ignored) {
            // 用户不存在或数据库报错会进这里，姓名留空，不把异常抛出去
            return "";
        }
    }

    /** 从当前请求取出 IP、浏览器标识和设备类型；没有 Web 请求时三项都为空。 */
    private ClientInfo resolveClientInfo() {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        // 异步或非 Web 线程没有 Servlet 请求，客户端三项都记空串
        if (!(attrs instanceof ServletRequestAttributes servletAttrs)) {
            return new ClientInfo("", "", "");
        }
        // getRequest：从上面的 Servlet 上下文里拿出这次 HTTP 请求
        HttpServletRequest request = servletAttrs.getRequest();
        // getRemoteAddr：发起这次请求的客户端 IP
        String ip = request.getRemoteAddr();
        // getHeader("User-Agent")：浏览器或 App 自己报上来的设备标识字符串
        String browser = request.getHeader("User-Agent");
        // 用设备标识判断是手机、平板还是电脑
        String deviceType = guessDeviceType(browser);
        // new ClientInfo 的圆括号是构造参数，按顺序是 IP、浏览器标识、设备类型
        // IP 或浏览器标识取不到时是 null，不能直接存，改成空串
        return new ClientInfo(ip == null ? "" : ip,
                browser == null ? "" : browser,
                deviceType);
    }

    /** 根据 User-Agent 判断设备是手机、平板还是电脑。 */
    private String guessDeviceType(String userAgent) {
        // 没有 User-Agent 时无法判断设备，记空串
        if (userAgent == null) return "";
        // 统一转小写，避免大小写导致关键字匹配不到
        String ua = userAgent.toLowerCase();
        // 手机端常见标识：通用 mobile、安卓、iPhone
        if (ua.contains("mobile") || ua.contains("android") || ua.contains("iphone")) return "Mobile";
        // 平板单独识别，避免被上面的手机规则或默认电脑盖掉
        if (ua.contains("ipad") || ua.contains("tablet")) return "Tablet";
        // 其余按电脑处理
        return "PC";
    }

    /** 一次请求要落库的客户端三项：来源 IP、浏览器标识、设备类型。 */
    private record ClientInfo(String ip, String browser, String deviceType) { }
}