package com.oacloud.ai.controller;

import com.oacloud.ai.client.OaInternalClient;
import com.oacloud.ai.service.AiAssistantService;
import com.oacloud.ai.service.PetService;
import com.oacloud.common.result.R;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 全局桌宠编排接口（右下角小窗）。
 *
 * <p>前端只渲染：数据聚合、状态判定、意图识别、动作执行全部由 PetService 完成。</p>
 *
 * <p>除 /dismiss 外都以请求头 X-User-Id 识别当前用户；/chat 写对话记录，/action 与 PUT /profile 改业务数据或偏好。</p>
 */
@Tag(name = "OA桌宠", description = "全局桌宠的待办提醒、问答编排、可视化日程与动作执行")
@RestController
@RequestMapping("/api/ai/pet")
@RequiredArgsConstructor
public class PetController {

    /** 桌宠业务：偏好、行为、聚合首页数据 */
    private final PetService petService;
    /** 对话服务：桌宠问答直接复用同一套模型配置与提示词 */
    private final AiAssistantService aiAssistantService;
    /** 业务服务内部客户端：把当前用户的真实数据拼成问答上下文 */
    private final OaInternalClient client;

    /**
     * 同步问答：直接返回完整回答，不走执行单/SSE，前端拿到就能渲染。
     * 先把当前用户的真实数据拼成上下文，避免模型对「我有多少待办」这类问题敷衍。
     */
    @Operation(summary = "桌宠轻量问答：同步返回完整回答，不走执行单/SSE")
    @PostMapping("/chat")
    public R<Map<String, Object>> chat(@RequestHeader("X-User-Id") Long userId,
                                       @RequestBody Map<String, Object> body) {
        // question 是用户原话；body 为空时按空串处理，交给下面的 prompt 走兜底
        String question = body == null ? "" : String.valueOf(body.getOrDefault("question", ""));

        // 注入当前用户的真实数据作为上下文，模型才能回答「我申请了多少条流程」这类问题，而不是敷衍说"我帮你查"
        StringBuilder ctx = new StringBuilder();
        // 流程统计拿不到就少一段上下文：少数据还能答，抛出去整轮问答就废了
        try {
            Map<String, Object> stat = client.processStatistics(userId);
            // 统计结果整体拼进上下文，不逐项挑字段，模型按字段名自己取用
            ctx.append("【当前用户流程统计】").append(stat).append("\n");
        } catch (Exception ignored) {}
        // 首页聚合失败同样降级：宁可答得笼统，也不让问答整体报错
        try {
            Map<String, Object> home = petService.home(userId);
            // todoCount/processTodoCount/rdmTodoCount 与首页卡片的待办数同源，原样写进上下文，模型才不会编
            ctx.append("【当前用户待办】共 ").append(home.get("todoCount"))
               .append(" 件（流程 ").append(home.get("processTodoCount"))
               .append("、研发 ").append(home.get("rdmTodoCount"))
               .append("），未读通知 ").append(home.get("unreadNotice")).append(" 条。\n");
            Object todos = home.get("todos");
            if (todos instanceof java.util.List<?> list) {
                ctx.append("待办清单：");
                // 只取名称，够模型点名回答「是哪几件」即可，不必把整条待办塞进去
                for (Object o : list) if (o instanceof Map<?, ?> m) ctx.append(m.get("name")).append("；");
                ctx.append("\n");
            }
        } catch (Exception ignored) {}

        // prompt 三段：人设与字数限制、必须基于真实数据作答的约束、上面拼的 ctx 与用户原话
        String prompt = "你是 OA 系统右下角的桌宠助手「小鲸」。回答简短、亲切、口语化，优先用中文，不超过 120 字。\n"
                + "必须基于下面的【当前用户真实数据】回答涉及数字/名单的问题，不要说\"我帮你查\"或\"请稍等\"，直接给出答案；数据里没有的就如实说没有记录。\n"
                + ctx + "\n用户问：" + question;
        Map<String, Object> req = new java.util.LinkedHashMap<>();
        // mode 可选 CHAT/SUMMARIZE/NOTICE/MAIL/REPORT/REPORT_PPT，桌宠只要口头回答，所以固定 CHAT
        req.put("mode", "CHAT");
        req.put("content", prompt);
        // 走统一对话入口：服务端按 userId 加载模型配置，mode=CHAT 只回文本、不产生执行单
        Map<String, Object> result = aiAssistantService.chat(userId, req);
        return R.ok(result);
    }

    /** 只读聚合：待办数、未读通知、宠物状态、碎碎念一次返回，/chat 拼上下文时复用的也是这份数据。 */
    @Operation(summary = "桌宠首页：待办/通知/状态/碎碎念聚合")
    @GetMapping("/home")
    public R<Map<String, Object>> home(
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        // 桌宠在登录页/登录态未就绪时也会轮询：没有身份就返回空态，避免 500 与整页异常堆栈
        if (userId == null) return R.ok(Map.of());
        return R.ok(petService.home(userId));
    }

    /** 只读：时间窗按「今天」由服务端算，前端只负责把返回的活动画成时间线。 */
    @Operation(summary = "可视化日程：当天活动时间线")
    @GetMapping("/daymap")
    public R<Map<String, Object>> daymap(
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        // 与 /home 同一口径：无身份时返回空时间线，不抛缺少请求头异常
        if (userId == null) return R.ok(Map.of());
        return R.ok(petService.daymap(userId));
    }

    /**
     * 只识别不执行：返回动作码、参数和 needConfirm，用户点确认后前端再调 /action 真正动数据。
     * 服务端目前走关键词规则（如「催办 + 流程编号」），不调模型，所以响应很快。
     */
    @Operation(summary = "自然语言意图识别（返回结构化动作，不执行）")
    @PostMapping("/intent")
    public R<Map<String, Object>> intent(@RequestHeader("X-User-Id") Long userId,
                                         @RequestBody Map<String, Object> body) {
        // body.text 是用户说的那句话；为空时按空串传，服务端会识别成默认的 CHAT 问答
        return R.ok(petService.intent(userId, body == null ? "" : String.valueOf(body.getOrDefault("text", ""))));
    }

    /** 写操作：只有 confirmed=true 才真执行并写审计；false 只记录一次「用户取消」。 */
    @Operation(summary = "执行确认后的动作（写审计）")
    @PostMapping("/action")
    public R<Map<String, Object>> action(@RequestHeader("X-User-Id") Long userId,
                                         @RequestBody Map<String, Object> body) {
        if (body == null) return R.fail("参数为空");
        // intent 是 /intent 返回的动作码（如 URGE_PROCESS）；不认识的动作服务端回 success=false，不抛异常
        String intent = String.valueOf(body.getOrDefault("intent", ""));
        // params 是意图自带的参数（如 processId、content）；不是对象就当空 Map，避免后面 NPE
        @SuppressWarnings("unchecked")
        Map<String, Object> params = body.get("params") instanceof Map<?, ?> m
                ? (Map<String, Object>) m : Map.of();
        // confirmed 缺省按 false 处理：宁可不动数据，也不能因为前端漏传就把动作执行了
        boolean confirmed = Boolean.parseBoolean(String.valueOf(body.getOrDefault("confirmed", false)));
        return R.ok(petService.action(userId, intent, params, confirmed));
    }

    /** 读偏好；库里还没这个用户时服务端先建默认行，再返回默认外观与免打扰设置。 */
    @Operation(summary = "读取宠物偏好")
    @GetMapping("/profile")
    public R<Map<String, Object>> profile(@RequestHeader("X-User-Id") Long userId) {
        return R.ok(petService.profile(userId));
    }

    /** 写偏好：只更新白名单字段（名字/皮肤/开关/免打扰时段/位置），body 为空时返回失败让前端提示。 */
    @Operation(summary = "保存宠物偏好")
    @PutMapping("/profile")
    public R<Void> saveProfile(@RequestHeader("X-User-Id") Long userId,
                               @RequestBody Map<String, Object> body) {
        return petService.saveProfile(userId, body) ? R.ok() : R.fail("保存失败");
    }

    /** 只回执不落库：真正计时在前端，服务端只算「几点再来提醒」，minutes 缺省 10 分钟。 */
    @Operation(summary = "稍后提醒（前端计时，服务端只回执）")
    @PostMapping("/dismiss")
    public R<Map<String, Object>> dismiss(@RequestBody(required = false) Map<String, Object> body) {
        Integer minutes = null;
        // minutes 可能传 "10" 也可能传 10，统一按字符串转；转不动就当没传，由服务端取默认值
        if (body != null && body.get("minutes") != null) {
            try { minutes = Integer.valueOf(body.get("minutes").toString()); } catch (NumberFormatException ignored) {}
        }
        // 首个参数传 null：这个动作不需要用户身份，只算提醒时间点
        return R.ok(petService.dismiss(null, minutes));
    }
}
