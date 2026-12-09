package com.oacloud.ai.controller;

import com.oacloud.ai.dto.AiConfigRequest;
import com.oacloud.ai.service.AiAssistantService;
import com.oacloud.ai.service.AiConfigService;
import com.oacloud.ai.service.AiScheduleIntentService;
import com.oacloud.ai.service.AiExecutionService;
import com.oacloud.ai.service.AiArtifactService;
import com.oacloud.ai.service.AiTriggerService;
import com.oacloud.ai.service.AiMemoryService;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ContentDisposition;
import org.springframework.http.MediaType;
import java.nio.charset.StandardCharsets;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * AI 助手入口（整个 AI 对话功能的总闸门）：对话与执行、SSE 流式、人工确认写操作、产物下载、配置与记忆。
 *
 * <p>一次对话的完整链路：前端 POST /chat 提交问题 → 后端建一条"执行单"(execution) 并返回它的 id →
 * 前端拿 id 去 GET /executions/{id}/stream 建立 SSE 长连接，实时收流式 token → 模型需要读写业务数据时
 * 会生成"待确认动作"，前端 POST /executions/{id}/actions/{actionId} 由用户点同意/拒绝 → 模型可能产出
 * 文件（Word/Excel/PPT），前端用 /artifacts/{id}/preview|download 预览或下载。</p>
 *
 * <p>本类只做参数接收与转交，业务判断、权限、落库全在各 Service 里。</p>
 */
@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
public class AiAssistantController {

    /** 对话服务：能力探测、会话与消息的增删查、模型连通性测试 */
    private final AiAssistantService aiAssistantService;
    /** 配置服务：读写 AI 运行配置（地址/密钥/模型名等，写库前会校验权限） */
    private final AiConfigService aiConfigService;
    /** 意图识别：先判断用户这句话是不是"帮我建个定时任务"，是就转成草稿而不走普通对话 */
    private final AiScheduleIntentService scheduleIntent;
    /** 执行服务：执行单的提交、流式订阅、停止、重新生成、确认动作、删会话 */
    private final AiExecutionService executions;
    /** 产物服务：模型生成的文件（草稿文档）的预览与下载 */
    private final AiArtifactService artifacts;
    /** 事件触发分析：业务事件（如风险预警）推给 AI 后生成的分析记录 */
    private final AiTriggerService triggerService;
    /** AI 记忆：长期记住的用户偏好/事实，可查可忘 */
    private final AiMemoryService memoryService;

    /** 读取 AI 配置（后台表单回显）；apiKey 不明文返回，只给"是否已配置"和末几位提示。 */
    @GetMapping("/admin/config")
    public R<Map<String, Object>> config(@RequestHeader("X-User-Id") Long userId) {
        // getConfig 内部校验 system:ai:manage 管理权限，普通用户调用会抛 BusinessException
        return R.ok(aiConfigService.getConfig(userId));
    }

    /** 保存 AI 配置：写库覆盖现有配置，之后所有对话都用新配置。 */
    @PutMapping("/admin/config")
    public R<Map<String, Object>> saveConfig(@RequestBody AiConfigRequest request,
                                              @RequestHeader("X-User-Id") Long userId) {
        // 请求体用 DTO（AiConfigRequest）接收，字段固定、便于做类型转换；apiKey 留空表示"沿用旧密钥"
        // 注意参数顺序：这里是配置在前、用户在后（不同 Service 的签名顺序不统一，看方法签名最准）
        return R.ok(aiConfigService.save(request, userId));
    }

    /** 测试模型连通性：拿"当前提交的配置"或"已保存的配置"发一次最小的模型请求，验证地址/密钥/模型名可用。 */
    @PostMapping("/admin/config/test")
    public R<Map<String, Object>> testConfig(@RequestBody(required = false) AiConfigRequest request,
                                              @RequestHeader("X-User-Id") Long userId) {
        // required = false 表示请求体可以不传，此时 request 为 null，Service 就改用库里已保存的配置去测
        // 只探测不写库，返回 {ok, message, model, durationMs}
        return R.ok(aiAssistantService.testConnection(userId, request));
    }

    /** 当前用户可用的 AI 能力清单：前端据此决定哪些按钮显示/置灰（如没配视觉模型就隐藏图片识别入口）。 */
    @GetMapping("/capabilities")
    public R<Map<String, Object>> capabilities(@RequestHeader("X-User-Id") Long userId) {
        return R.ok(aiAssistantService.capabilities(userId));
    }

    /** 我的会话列表（左侧历史对话栏），只返回本人会话，按最近更新时间倒序。 */
    @GetMapping("/conversations")
    public R<List<Map<String, Object>>> conversations(@RequestHeader("X-User-Id") Long userId) {
        return R.ok(aiAssistantService.conversations(userId));
    }

    /**
     * 会话内消息，附带每次 AI 回答的工具轨迹（"查了哪张表、调了哪个工具、花了多久"）。
     *
     * @param conversationId 会话编号，来自路径
     */
    @GetMapping("/conversations/{conversationId}/messages")
    public R<List<Map<String, Object>>> messages(@PathVariable Long conversationId,
                                                 @RequestHeader("X-User-Id") Long userId) {
        // 两步组合：messages 先查出该会话的问答列表（含本人校验）；
        // enrich 再按执行单 id 把每次回答的工具调用轨迹、耗时、产物 id 补进去，供前端展开"思考过程"
        return R.ok(executions.enrich(userId, conversationId, aiAssistantService.messages(conversationId, userId)));
    }

    /**
     * 对话主入口。
     * 路径数组同时映射 /chat 和 /executions：前端旧版调 /chat，新版调 /executions，两个地址行为一致。
     *
     * <p>请求体：{@code {"content":"帮我统计本月各部门报销总额"}}等。返回两种可能：
     * 定时任务草稿（含 timeRule/action/recipients，等用户确认后再调 /api/ai/scheduled-tasks 保存），
     * 或者执行单（含 id、状态），前端随后去订阅 stream 收流式回答。</p>
     */
    @PostMapping({"/chat", "/executions"})
    public R<Map<String, Object>> chat(@RequestBody Map<String, Object> request,
                                       @RequestHeader("X-User-Id") Long userId) {
        // draft() 先用规则+模型判断这句话是不是"建定时任务"：
        // 命中就返回一份草稿 Map（不落库、不建会话），命中不了返回 null
        Map<String, Object> draft = scheduleIntent.draft(userId, request);
        // 命中草稿就只回草稿让用户确认；否则走正常对话，submit() 建执行单并异步开始跑模型
        return R.ok(draft == null ? executions.submit(userId, request) : draft);  // 三元：命中定时任务草稿 → 只回草稿待确认；否则建执行单走正常对话
    }

    /**
     * 订阅执行进度：SSE（Server-Sent Events）长连接，服务端单向不断往前端推事件，
     * 事件名分三类：token（模型吐的字，边生成边显示）、stage（当前阶段，如"正在查询数据库"）、done（结束，带最终结果）。
     *
     * <p>为什么返回 {@code SseEmitter} 而不是 R：SSE 要求响应体是一串 {@code data:...} 文本流，
     * 不能套统一 JSON 外壳，所以这里直接返回 Spring 的流式对象，由框架维持连接直到 done 或超时。</p>
     *
     * <p>{@code produces = MediaType.TEXT_EVENT_STREAM_VALUE} 就是声明响应类型 text/event-stream，
     * 浏览器/前端 EventSource 靠这个头识别这是流式响应。</p>
     */
    @GetMapping(value = "/executions/{id}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public org.springframework.web.servlet.mvc.method.annotation.SseEmitter stream(
            @PathVariable String id, @RequestHeader("X-User-Id") Long userId) {
        // subscribe 内部把该执行单注册进内存订阅表，模型每产出一段就推一次；用户关页面则连接断开自动清理
        return executions.subscribe(userId, id);
    }

    /** 查执行详情与工具轨迹（刷新页面后恢复现场用），id 是执行单编号（字符串，因为提交时由后端生成 UUID）。 */
    @GetMapping("/executions/{id}")
    public R<Map<String, Object>> execution(@PathVariable String id, @RequestHeader("X-User-Id") Long userId) {
        return R.ok(executions.detail(userId, id));
    }

    /** 停止执行：打断正在跑的模型调用，保留已生成的部分内容，状态置为已取消。 */
    @PostMapping("/executions/{id}/stop")
    public R<Map<String, Object>> stopExecution(@PathVariable String id, @RequestHeader("X-User-Id") Long userId) {
        return R.ok(executions.stop(userId, id));
    }

    /** 基于同一提问重新生成一版回答（"重新回答"按钮）。 */
    @PostMapping("/executions/{id}/regenerate")
    public R<Map<String, Object>> regenerate(@PathVariable String id, @RequestBody Map<String, Object> request,
                                              @RequestHeader("X-User-Id") Long userId) {
        // requestKey 是前端给这次重生成编的幂等键：网络重试时同一个 key 只会生成一份，避免重复扣费/重复回答
        // Objects.toString(x, "") 是"安全转字符串"：x 为 null 时用默认值 ""，不会 NPE
        return R.ok(executions.regenerate(userId, id, Objects.toString(request.get("requestKey"), "")));
    }

    /**
     * 用户确认/取消模型提议的写操作（如"帮你提交这张报销单，确认吗？"）。
     * 请求体：{@code {"approved":true}}。
     */
    @PostMapping("/executions/{id}/actions/{actionId}")
    public R<Map<String, Object>> decide(@PathVariable String id, @PathVariable String actionId,
                                         @RequestBody Map<String, Object> request, @RequestHeader("X-User-Id") Long userId) {
        // instanceof Boolean approved 是"模式匹配"写法：既判断是不是布尔，又在成立时直接赋给变量 approved
        // 只接受真正的 true/false（JSON 的布尔类型）；传字符串 "true" 也拒绝，防止被宽松转换后误执行写操作
        if (!(request.get("approved") instanceof Boolean approved)) throw new BusinessException("请明确确认或取消操作");
        // 真正执行/放弃那个写动作：同意才调业务接口（提交流程、发消息等），并把结果写进执行轨迹
        return R.ok(executions.decide(userId, id, actionId, approved));
    }

    /** 在线预览产物（模型生成的 Word/Excel/PPT/Markdown），返回结构化内容供前端渲染，不下载。 */
    @GetMapping("/artifacts/{id}/preview")
    public R<Map<String, Object>> preview(@PathVariable String id, @RequestHeader("X-User-Id") Long userId) {
        return R.ok(artifacts.preview(userId, id));
    }

    /**
     * 下载产物：直接返回文件二进制流，所以不用 R 包装，而是用 {@link ResponseEntity}（能自己控制状态码、响应头、响应体）。
     *
     * <p>{@code ResponseEntity<byte[]>} = 响应体是一个字节数组，浏览器收到就是文件本身。</p>
     */
    @GetMapping("/artifacts/{id}/download")
    public ResponseEntity<byte[]> download(@PathVariable String id, @RequestHeader("X-User-Id") Long userId) {
        // download() 返回一条产物记录 Map：file_bytes 是生成时就存进 aoa_ai_artifact 表的二进制内容，
        // media_type 是 MIME 类型（如 application/vnd.openxmlformats-officedocument.wordprocessingml.document），file_name 是下载时的文件名
        var file = artifacts.download(userId, id);
        byte[] bytes = (byte[]) file.get("file_bytes");  // file_bytes 在 Map 里是 Object，取出后强转成字节数组
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(file.get("media_type").toString()))  // 200 + 按产物真实 MIME 类型返回，浏览器据此决定打开方式
                // Content-Disposition: attachment 告诉浏览器"这是附件，请下载而不是直接打开"；
                // filename 指定 UTF-8 编码，否则中文文件名会变成乱码
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.get("file_name").toString(), StandardCharsets.UTF_8).build().toString())
                // X-Content-Type-Options: nosniff 禁止浏览器自己猜文件类型（防 XSS）；no-store 表示不要缓存这个文件
                .header("X-Content-Type-Options", "nosniff").header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .contentLength(bytes.length).body(bytes);  // 声明内容长度并写入文件字节
    }

    /** 删除会话及其消息、执行记录（级联清理，避免留下孤儿数据）。 */
    @DeleteMapping("/conversations/{conversationId}")
    public R<Void> deleteConversation(@PathVariable Long conversationId,
                                      @RequestHeader("X-User-Id") Long userId) {
        executions.deleteConversation(userId, conversationId);  // 级联删除会话、消息与执行记录（归属校验在服务层）
        // 无返回值：R.ok() 表示成功，前端只判断 code
        return R.ok();
    }

    /**
     * 我的事件触发分析列表（业务系统推事件给 AI 后，AI 自动分析出的结论记录）。
     *
     * @param page 第几页，来自 {@code ?page=1}
     */
    @GetMapping("/triggers")
    public R<Map<String, Object>> triggers(@RequestParam(defaultValue = "1") int page,
                                           @RequestHeader("X-User-Id") Long userId) {
        return R.ok(triggerService.list(userId, page));
    }

    /** 单条触发分析详情：含事件原文、AI 分析结论、关联业务对象。 */
    @GetMapping("/triggers/{triggerId}")
    public R<Map<String, Object>> triggerDetail(@PathVariable Long triggerId,
                                                @RequestHeader("X-User-Id") Long userId) {
        return R.ok(triggerService.detail(userId, triggerId));
    }

    /** 我的 AI 记忆列表（AI 长期记住的关于你的事实，如"你负责研发部"）。 */
    @GetMapping("/memories")
    public R<Map<String, Object>> memories(@RequestHeader("X-User-Id") Long userId) {
        return R.ok(memoryService.myMemories(userId));
    }

    /** 删除一条 AI 记忆（软删：库里标记失效，不让 AI 再引用）。 */
    @DeleteMapping("/memories/{memoryId}")
    public R<Void> deleteMemory(@PathVariable Long memoryId,
                                @RequestHeader("X-User-Id") Long userId) {
        // forget 只允许删本人的记忆，别人的 memoryId 传进来不生效
        memoryService.forget(userId, memoryId);
        return R.ok();
    }
}
