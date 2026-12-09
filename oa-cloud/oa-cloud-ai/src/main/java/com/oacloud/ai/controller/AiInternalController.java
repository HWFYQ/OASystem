package com.oacloud.ai.controller;

import com.oacloud.ai.service.AiCompletionService;
import com.oacloud.common.result.R;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 供其它微服务（Feign）调用的一次性文本生成接口。
 *
 * <p>与 <code>/api/ai/chat</code> 的区别：这里<b>不创建会话、不落消息记录</b>。
 * 像「Agent 自动催办」这类系统自动产生的文本，不该出现在用户自己的 AI 对话历史里。</p>
 *
 * <p>模型不可用时（未配 Key、超时）会抛业务异常，调用方应当捕获并降级。</p>
 */
@Slf4j
@RestController
@RequestMapping("/api/ai/internal")
@RequiredArgsConstructor
public class AiInternalController {

    /** 内部调用不传 systemPrompt 时用的默认人设：要求回答简洁、直接给结果 */
    private static final String DEFAULT_SYSTEM =
            "你是企业 OA 办公系统的智能助手，回答简洁、正式，直接给出结果，不要解释推理过程。";

    /** 一次性文本生成：内部服务借它调用模型，不建会话、不落消息 */
    private final AiCompletionService completionService;
    /** 事件触发服务：供其它服务登记业务事件并触发 AI 分析 */
    private final com.oacloud.ai.service.AiTriggerService triggerService;

    /**
     * 内部一次性生成：不建会话、不落消息；供其它微服务 Feign 调用，无独立权限码，靠网关注入的 X-User-Id 识别调用者。
     * 请求体键 systemPrompt（可选，缺省用类顶部 DEFAULT_SYSTEM）、userPrompt（必填，空则返回失败）。
     * 返回 {text:生成文本}；不写数据库；模型不可用时由 Service 抛业务异常，调用方应捕获降级。
     * userPrompt 为空时返回失败而不是抛异常，方便调用方判 code。
     */
    @PostMapping("/generate")
    public R<Map<String, Object>> generate(@RequestBody(required = false) Map<String, Object> request,
                                           @RequestHeader("X-User-Id") Long userId) {
        Map<String, Object> body = request == null ? new LinkedHashMap<>() : request;  // 三元：请求体为空 → 新建空 Map 兜底，否则用原请求
        String systemPrompt = str(body.get("systemPrompt"));  // 可选人设，取不到就是空串
        String userPrompt = str(body.get("userPrompt"));  // 必填问题
        // 问题为空直接回失败码，不抛异常，调用方按 code 判断
        if (userPrompt.isEmpty()) {
            return R.fail("userPrompt 不能为空");
        }
        // complete 的两个参数：系统人设在前、用户问题在后；systemPrompt 没传就用类顶部的默认人设
        String text = completionService.complete(
                systemPrompt.isEmpty() ? DEFAULT_SYSTEM : systemPrompt, userPrompt);  // 三元：人设为空 → 用默认人设，否则用传入值
        Map<String, Object> data = new LinkedHashMap<>();  // 返回体：只放一个 text 键
        // 只回 text 一个键，调用方拿到就能拼消息，不必知道会话/消息表结构
        data.put("text", text);
        // 模型可能返回 null，日志里按 0 字记，便于排查「调用了但没内容」
        log.info("内部生成接口被调用 userId={} chars={}", userId, text == null ? 0 : text.length());
        return R.ok(data);
    }

    /**
     * 事件触发登记（微服务间调用，如 rdm 预警生成后推送 BLOCK 级事件）。
     * body: {type, bizKey, title, payload}；userId 取事件接收人（Agent 以其身份分析）。
     * 返回 {triggerId}；会写库（aoa_ai_trigger），payload 不是对象时按空对象存。
     * 无权限码（内网接口）；登记幂等，分析异步执行不阻塞调用方，登记失败只回文案。
     */
    @PostMapping("/triggers")
    public R<Map<String, Object>> trigger(@RequestBody Map<String, Object> request,
                                          @RequestHeader("X-User-Id") Long userId) {
        String type = str(request.get("type"));  // 事件类型（如预警等级）
        String bizKey = str(request.get("bizKey"));  // 业务唯一键，同一键重复登记只留一条
        String title = str(request.get("title"));  // 事件标题
        if (type.isEmpty() || bizKey.isEmpty() || title.isEmpty()) {  // 三个必填字段缺一即拒绝
            return R.fail("type/bizKey/title 不能为空");
        }
        Object payload = request.get("payload");  // 调用方自定义的载荷对象，可以没有
        Long triggerId;  // 登记成功后返回的触发记录编号
        try {
            Map<String, Object> payloadMap = new LinkedHashMap<>();  // 载荷键统一转字符串后再落库
            // payload 是调用方自定义的 JSON 对象，键统一转成字符串再落库；不是对象就当空 payload
            if (payload instanceof Map<?, ?> m) {
                for (Map.Entry<?, ?> entry : m.entrySet()) {  // entrySet()：把 Map 变成可遍历的键值对集合，entry 就是一组键值对
                    payloadMap.put(String.valueOf(entry.getKey()), entry.getValue());  // 键转字符串，值原样保留
                }
            }
            triggerId = triggerService.register(userId, type, bizKey, title, payloadMap);  // 参数依次：接收人、事件类型、业务键、标题、载荷
        } catch (Exception e) {
            // 登记失败只回文案：调用方是别的微服务，异常栈传过去没用，日志里留原因即可
            log.warn("触发登记失败 type={} bizKey={} err={}", type, bizKey, e.getMessage());
            return R.fail("触发登记失败");
        }
        if (triggerId != null) {  // 登记成功才异步触发分析
            // 分析在后台执行（Agent 循环分钟级），登记方立即返回
            java.util.concurrent.CompletableFuture.runAsync(() -> {
                try {
                    triggerService.processPendingById(triggerId);  // 后台线程跑 Agent 分析，登记方立即返回
                } catch (Exception e) {
                    log.warn("触发分析失败 triggerId={} err={}", triggerId, e.getMessage());
                }
            });
        }
        return R.ok(Map.of("triggerId", triggerId == null ? 0L : triggerId));  // 三元：没登记成功回 0，避免前端拿到 null
    }

    /**
     * 私有工具方法，只在本类用；数字/布尔等非字符串入参也能安全转。
     * 把任意值转成去掉首尾空格的字符串；null 变成空串，上面的「不能为空」校验才不用到处判空。
     */
    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value).trim();  // 三元：null → 空串；否则转字符串并去首尾空格
    }
}
