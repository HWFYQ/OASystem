package com.oacloud.ai.service;

import com.alibaba.fastjson2.JSON;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 图像识别（视觉 / OCR）。
 *
 * <p><b>为什么单独配一家模型：文本对话模型不支持图片输入。</b>
 * 对话、工具调用、智能体走文本模型（默认 glm-4-flash）；只有图片识别走这里配置的视觉模型
 * （如 glm-4v-flash / glm-4.6v-flash），两者并存互不影响。</p>
 *
 * <p>视觉模型<b>不要选推理型</b>（glm-5.3-flash、glm-4.5v 等）：它们会先把输出消耗在
 * {@code reasoning_content}（思考过程）上，max_tokens 不足时正文被挤空，表现为识别无结果。</p>
 *
 * <p>调用的是 OpenAI 兼容的 Chat Completions 视觉格式：
 * {@code messages[0].content = [{type:image_url,...},{type:text,...}]}。
 * 不同厂商的视觉模型细节可能有差异，所以提供了「连接测试」接口，
 * 管理员填完配置可立刻验证通不通，不必等到真正识别时才发现配错。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiVisionService {

    /**
     * 探测用的小图（160×80 白底黑字 "OK"），只用来验证接口地址、密钥与模型名是否可用。
     * <b>不能用 1×1 图</b>：实测智谱会拒绝过小的图片（1210 图片输入格式/解析错误），
     * 会让「连接测试」在配置完全正确时报失败。
     */
    private static final String PROBE_IMAGE =
            "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAKAAAABQCAYAAACeXX40AAAAAXNSR0IArs4c6QAAAARnQU1BAACxjwv8YQUAAAAJcEhZcwAADsMAAA7DAcdvqGQAAALCSURBVHhe7dnhrdswDEVhj+eBPI53ySrZxEXQl7amKJmUVd0AOR/gP0WiGtAJlTwvByC02H8AZiJASBEgpAgQUgQIKQKEFAFCigAhRYCQIkBIESCkCBBSBAgpAoQUAUKKACFFgJAiQEgRIKQIEFIECCkChBQBQooAIfV5AT73Y12WY6lc28O+IeCx/bPGdqSXcO5p3Z/2VejwMQE+tjK25rXuRziBOwES33+lD9DZ4MwVmoi9ATr3RnxjaQM8hRHY5Ozr33oCJL4pdAHe2ODnvhYRNidhOsDHsXXeG3JEAT6PfU0E5CkCboSVCpD4ZpIEaCdY9wabI7m6TjhA4ptNEKDZ5Myv2YKdpJW4QgESn8L8AM3USh+9VmS9ywCJT2V6gOfjdz3u77OJxyuwGaCdosQ30/QAT39wvnX8vpmAvDWrARKf2uQAA7F0OD9FsROuFmAZ35iJjIzJAQaOyw6Xx3oRoBefDRQzfGGA67FW4xt7X7j2hQGer9/f+cqJOOjWcGFygGajB+1y7jugje9H8WTFCRnDaQMc8iMksKYToPdr1z6hcdfCUJMDtJvsTKu0wLEefWRXTNPKehhmeoA2htv7G1mv+BXcUj4VcdfEEPMDjByZYfbHQyWuVID29cH3oIsgQHsMt4/EJhtKbVRlA/SO4lsfFNRIAiwnV8cxZ+NrhdURoHcUd39QUCUK0PuzR3yD7QS9DLgrQP8em/8P0nQBvhRT7CLE7OvfegN0Y8+9H23aAF+cKZO5QhPpRoDe14Xqd02k6QP8UU6aiysTwa0A/Q/J5dRFyMcE+Iez2X+vzsdjdwN8KY7/znvByecFiK9CgJAiQEgRIKQIEFIECCkChBQBQooAIUWAkCJASBEgpAgQUgQIKQKEFAFCigAhRYCQIkBIESCkCBBSBAgpAoQUAUKKACFFgJAiQEgRIKR+AasSAJitmbPIAAAAAElFTkSuQmCC";

    // 通用识别提示词：调用方没传 prompt 时用它；票据类按「字段：值」列，普通图保留原有排版
    private static final String DEFAULT_PROMPT =
            "请识别图片中的内容。如果是票据、发票、表单等结构化单据，"
                    + "请按「字段：值」的形式逐项列出关键字段；如果是普通文字图片，请完整输出文字并保留原有排版。";

    // 配置白名单：键是 aoa_system_setting.setting_key，值是管理页展示名；
    // saveConfig 只允许写这几项，test 时也靠它们把表单值覆盖到配置上
    private static final Map<String, String> SETTING_NAMES = Map.of(
            // 总开关：为 false 时 recognize / recognizeText 直接提示「未启用」
            "ai.vision.enabled", "启用AI图像识别",
            // 视觉接口根地址，调用时后面拼 /chat/completions
            "ai.vision.baseUrl", "视觉模型接口地址",
            // 传给上游的 model 字段，决定用哪个视觉模型
            "ai.vision.model", "视觉模型名称",
            // 调用时放在 Authorization: Bearer 后面
            "ai.vision.apiKey", "视觉模型API Key",
            // 单张图片体积上限（MB），识别前用来挡超大图
            "ai.vision.maxImageMb", "单张图片大小上限");

    /** 直接读写 aoa_system_setting 的 AI 分组（视觉模型配置） */
    private final JdbcTemplate jdbcTemplate;
    /** 权限校验：识别按 ai:vision:recognize，配置读写按 system:ai:manage */
    private final PermissionGuard permissionGuard;

    // ==================== 图像识别 ====================

    /** 识别一张图片：校验开关与配置，调用视觉模型后返回文字、模型名与耗时。 */
    public Map<String, Object> recognize(Long userId, Map<String, Object> params) {
        // 权限点 ai:vision:recognize 决定谁能用图像识别
        permissionGuard.require(userId, "ai:vision:recognize");
        VisionConfig config = config();
        // 开关关闭或地址/密钥/模型不全时提前报错，不带着空配置去请求上游
        if (!config.enabled()) throw new BusinessException("AI 图像识别未启用");
        if (!config.ready()) throw new BusinessException("视觉模型尚未完成配置，请联系系统管理员");

        // image 允许纯 base64 或 data URI，统一由 normalizeImage 规整；prompt 为空时用通用提示词
        String image = normalizeImage(text(params == null ? null : params.get("image")));
        String prompt = text(params == null ? null : params.get("prompt"));
        if (prompt.isBlank()) prompt = DEFAULT_PROMPT;
        // 提示词太长会挤占 max_tokens，导致正文被截断，所以限制在 1000 字内
        if (prompt.length() > 1000) throw new BusinessException("识别要求不能超过1000个字符");

        // 后端自己计时，前端用 durationMs 展示识别耗时
        long startedAt = System.currentTimeMillis();
        String content = callVision(config, image, prompt, userId);
        // 返回字段：content 识别文字，model 实际模型，durationMs 耗时
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("content", content);
        result.put("model", config.model());
        result.put("durationMs", System.currentTimeMillis() - startedAt);
        return result;
    }

    /**
     * 供发票识别等场景复用：用指定提示词识别图片，返回模型输出原文。
     * 与 recognize 的区别是不套通用提示词、不包装结果，调用方自己解析。
     */
    public String recognizeText(Long userId, String image, String prompt) {
        VisionConfig config = config();
        if (!config.enabled()) throw new BusinessException("AI 图像识别未启用");
        if (!config.ready()) throw new BusinessException("视觉模型尚未完成配置，请联系系统管理员");
        if (prompt == null || prompt.isBlank()) throw new BusinessException("识别要求不能为空");
        return callVision(config, normalizeImage(image), prompt, userId);
    }

    /** 组装 OpenAI 兼容的视觉消息体，调用 /chat/completions 并取回模型正文。 */
    private String callVision(VisionConfig config, String image, String prompt, Long userId) {
        // content 是数组，顺序很关键：先放 image_url 图片，再放 text 提示词，厂商按顺序理解
        Map<String, Object> imagePart = new LinkedHashMap<>();
        imagePart.put("type", "image_url");
        imagePart.put("image_url", Map.of("url", image));
        Map<String, Object> textPart = new LinkedHashMap<>();
        textPart.put("type", "text");
        textPart.put("text", prompt);

        // OpenAI 视觉格式：一条 user 消息，content 里同时带图片和文字
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "user");
        message.put("content", List.of(imagePart, textPart));

        // 请求体：model 选视觉模型，messages 只放这一条；temperature 0.1 让识别结果稳定可复现
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", config.model());
        body.put("messages", List.of(message));
        body.put("temperature", 0.1);
        // 不同厂商视觉模型的 max_tokens 上限不同：智谱 glm-4v/glm-4.6v/glm-5.3 系列限制为 1024
        body.put("max_tokens", visionMaxTokens(config.model()));

        try {
            // 先用 String 收原文：厂商可能返回非 application/json（如 octet-stream），
            // 直接转 Map 会抛出看不懂的解析异常，先拿原文才能给出有用的提示。
            String raw = client(config)           // 按当前视觉配置构造 RestClient（超时随之生效）
                    .post()                        // 视觉理解走 chat/completions，POST
                    .uri(config.baseUrl() + "/chat/completions")   // 根地址拼对话补全路径
                    .header("Authorization", "Bearer " + config.apiKey())  // 密钥放 Authorization 头
                    .contentType(MediaType.APPLICATION_JSON)       // 请求体是 JSON（messages 里带图片 base64）
                    .body(body)                    // body 含 model/messages/max_tokens/temperature
                    .retrieve()                    // 发送；错误码交给下面的 onStatus 统一转成中文提示
                    .onStatus(HttpStatusCode::isError, (req, res) -> {
                        String errorBody = "";
                        try {
                            errorBody = new String(res.getBody().readAllBytes(), StandardCharsets.UTF_8);
                        } catch (Exception ignored) {
                            // 读不到响应体就只报状态码
                        }
                        // 把厂商响应体截断后拼进异常，配错密钥/模型时管理员能直接看到原因
                        throw new BusinessException("视觉模型返回 HTTP "
                                + res.getStatusCode().value() + "：" + brief(errorBody));
                    })
                    .body(String.class);
            // 先把响应原文解析成 Map，再从 choices[0].message.content 取正文
            Map<?, ?> response = parseJson(raw);
            String content = extractContent(response);
            if (content == null || content.isBlank()) throw new BusinessException("视觉模型未返回任何内容");
            return content;
        } catch (BusinessException exception) {
            // 业务异常已经是给用户看的提示，原样抛出
            throw exception;
        } catch (Exception exception) {
            // 网络/超时等底层异常兜底成统一提示，原始异常只打日志
            log.warn("AI 图像识别失败 userId={}", userId, exception);
            throw new BusinessException("图像识别失败：" + rootMessage(exception));
        }
    }

    // ==================== 配置管理 ====================

    /** 读取视觉配置供管理页展示；API Key 只回传是否配置与末四位，不回传明文。 */
    public Map<String, Object> getConfig(Long userId) {
        // 公开读取：普通用户也需要知道视觉模型是否就绪、单张图片上限等。
        // 真实 API Key 不会返回（仅返回是否已配置和脱敏后四位）。
        VisionConfig config = config();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("enabled", config.enabled());
        result.put("baseUrl", config.baseUrl());
        result.put("model", config.model());
        result.put("maxImageMb", config.maxImageMb());
        // 密钥只回两个脱敏信息：是否已配置（布尔），以及末四位提示（未配置时给空串），永不回传明文
        result.put("apiKeyConfigured", !config.apiKey().isBlank());
        result.put("apiKeyHint", config.apiKey().isBlank() ? "" : hint(config.apiKey()));
        // ready 表示地址/密钥/模型三要素齐全，前端据此决定「识别」按钮是否可点
        result.put("ready", config.ready());
        return result;
    }

    /** 保存视觉配置：字段为 null 表示不覆盖，clearApiKey=true 才清空密钥。 */
    public Map<String, Object> saveConfig(Map<String, Object> params, Long userId) {
        permissionGuard.require(userId, AiConfigService.MANAGE_PERMISSION);
        if (params == null) throw new BusinessException("配置不能为空");
        // 先读当前配置：下面只更新传了值的字段，没传的保持库里原样
        VisionConfig current = config();

        // 总开关：前端传了才更新，统一转成 true/false 字符串落库（"1"/"on" 之类一律按 false 处理）
        if (params.get("enabled") != null) {
            upsert("ai.vision.enabled", String.valueOf(Boolean.parseBoolean(String.valueOf(params.get("enabled")))), userId);
        }
        if (params.get("baseUrl") != null) {
            // 统一去掉末尾 /，后面调用处直接拼 /chat/completions
            String baseUrl = normalizeUrl(text(params.get("baseUrl")));
            upsert("ai.vision.baseUrl", baseUrl, userId);
        }
        if (params.get("model") != null) {
            // 模型名限制 1-100 字符，防止误填整段说明或空串
            String model = text(params.get("model"));
            if (model.isBlank() || model.length() > 100) throw new BusinessException("模型名称需为 1-100 个字符");
            upsert("ai.vision.model", model, userId);
        }
        if (params.get("maxImageMb") != null) {
            // 图片上限限定 1-20MB，避免把超大图塞给模型拖垮识别
            int value = range(params.get("maxImageMb"), 1, 20, "图片大小上限需在 1-20 MB 之间");
            upsert("ai.vision.maxImageMb", String.valueOf(value), userId);
        }
        // clearApiKey 与 apiKey 互斥：前者显式清空，后者非空才覆盖，留空表示保留旧密钥
        if (Boolean.TRUE.equals(params.get("clearApiKey"))) {
            upsert("ai.vision.apiKey", "", userId);
        } else if (params.get("apiKey") != null && !text(params.get("apiKey")).isBlank()) {
            String key = text(params.get("apiKey"));
            if (key.length() > 1000) throw new BusinessException("API Key 长度不能超过 1000 个字符");
            upsert("ai.vision.apiKey", key, userId);
        }
        log.info("AI 视觉配置已更新 userId={}", userId);
        return getConfig(userId);
    }

    /** 用 160×80 的小图探测一次，验证接口地址、密钥、模型名是否可用。 */
    public Map<String, Object> test(Long userId, Map<String, Object> params) {
        permissionGuard.require(userId, AiConfigService.MANAGE_PERMISSION);
        // 带 params 时用表单里还没保存的值试连；params 为空则直接用库里已保存的配置
        VisionConfig config = params == null || params.isEmpty() ? config() : resolve(params, config());
        // 三要素缺一项就没必要发请求，直接提示先填配置
        if (!config.ready()) throw new BusinessException("请先填写接口地址、模型名称与 API Key");

        long startedAt = System.currentTimeMillis();
        Map<String, Object> result = new LinkedHashMap<>();
        try {
            // 用内置 PROBE_IMAGE 走一次真实识别，能返回即说明地址、密钥、模型都通
            callVision(config, PROBE_IMAGE, "回复 ok", userId);
            result.put("ok", true);
            result.put("message", "连接成功，模型 " + config.model() + " 可用");
        } catch (BusinessException exception) {
            // 连接测试不向上抛异常：失败也返回 ok=false + 原因，管理页直接展示
            result.put("ok", false);
            result.put("message", exception.getMessage());
        } catch (Exception exception) {
            result.put("ok", false);
            result.put("message", "连接失败：" + rootMessage(exception));
        }
        // 回填本次试连用的模型与地址，管理页显示「测的是哪套配置」；durationMs 是整次请求耗时
        result.put("model", config.model());
        result.put("baseUrl", config.baseUrl());
        result.put("durationMs", System.currentTimeMillis() - startedAt);
        return result;
    }

    // ==================== 配置读取 ====================

    /** 从 aoa_system_setting 汇总视觉配置；开关默认开、图片上限默认 5MB。 */
    public VisionConfig config() {
        Map<String, String> settings = settings();
        return new VisionConfig(
                // 开关缺省 true：没配置过也允许用，能否真正调用再由 ready() 卡密钥和模型
                bool(settings, "ai.vision.enabled", true),
                // 接口地址统一去掉末尾 /；库里没配就是空串
                normalizeUrl(value(settings, "ai.vision.baseUrl")),
                value(settings, "ai.vision.apiKey"),
                value(settings, "ai.vision.model"),
                // maxImageMb 库里存的是字符串，解析失败也回落 5
                integer(settings, "ai.vision.maxImageMb", 5));
    }

    /** 用本次请求里传了的配置覆盖当前配置，供「保存前试连」使用。 */
    private VisionConfig resolve(Map<String, Object> params, VisionConfig current) {
        // 只有 params 里明确给了值才覆盖，null 表示沿用当前配置
        String baseUrl = params.get("baseUrl") == null ? current.baseUrl() : normalizeUrl(text(params.get("baseUrl")));
        String model = params.get("model") == null ? current.model() : text(params.get("model"));
        String apiKey = current.apiKey();
        // apiKey 单独判断：空串不能把已保存的密钥冲掉
        if (!text(params.get("apiKey")).isBlank()) apiKey = text(params.get("apiKey"));
        // 开关字段没传就沿用当前值；传了就把任意入参转成字符串再按 true/false 解析
        boolean enabled = params.get("enabled") == null
                ? current.enabled() : Boolean.parseBoolean(String.valueOf(params.get("enabled")));
        // 数字字段走和保存时一样的 1-20MB 校验
        int maxImageMb = params.get("maxImageMb") == null
                ? current.maxImageMb() : range(params.get("maxImageMb"), 1, 20, "图片大小上限需在 1-20 MB 之间");
        return new VisionConfig(enabled, baseUrl, apiKey, model, maxImageMb);
    }

    /** 视觉请求超时：连接 20 秒、读取 120 秒，图片推理比纯文本慢。 */
    private RestClient client(VisionConfig config) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(20));
        factory.setReadTimeout(Duration.ofSeconds(120));
        return RestClient.builder().requestFactory(factory).build();
    }

    // ==================== 图片处理 ====================

    /** 接受纯 base64 或 data URI，统一成 data URI；并校验体积 */
    private String normalizeImage(String image) {
        if (image.isBlank()) throw new BusinessException("请先选择图片");
        String value = image.trim();
        // base64 每 3 字节变 4 字符，上限按 4/3 换算成字符数，再留 200 字符给 data URI 头
        int maxChars = config().maxImageMb() * 1024 * 1024 * 4 / 3 + 200;
        if (value.length() > maxChars) {
            throw new BusinessException("图片超过 " + config().maxImageMb() + "MB 上限，请压缩后重试");
        }
        // 已经是 data URI 直接透传，MIME 类型由调用方提供
        if (value.startsWith("data:")) return value;
        if (value.contains(",") && value.indexOf(',') < 40) {
            // 形如 "data:image/png;base64,xxx" 已被上面拦掉，这里只防异常输入
            throw new BusinessException("图片格式无法识别");
        }
        // 裸 base64 默认按 jpeg 包装成 data URI
        return "data:image/jpeg;base64," + value;
    }

    /** 从 choices[0].message.content 取正文；兼容纯字符串与分段数组两种返回。 */
    @SuppressWarnings("unchecked")
    private String extractContent(Map<?, ?> response) {
        if (response == null) return null;
        // 响应结构：choices 数组，取第一条的 message.content
        Object choices = response.get("choices");
        if (!(choices instanceof List<?> list) || list.isEmpty()) return null;
        Object first = list.get(0);
        if (!(first instanceof Map<?, ?> choice)) return null;
        Object message = choice.get("message");
        if (!(message instanceof Map<?, ?> map)) return null;
        Object content = map.get("content");
        if (content instanceof String text && !text.isBlank()) return text;
        // 部分厂商把 content 返回成 [{type:"text",text:"..."}] 数组，需要逐段拼接
        if (content instanceof List<?> parts) {
            StringBuilder builder = new StringBuilder();
            for (Object part : parts) {
                if (part instanceof Map<?, ?> item && item.get("text") != null) {
                    builder.append(item.get("text"));
                }
            }
            if (!builder.isEmpty()) return builder.toString();
        }
        // 正文为空但存在 reasoning_content：说明 max_tokens 被思考过程吃光
        // 推理型模型（如 glm-5.3-flash）会先输出思考过程，max_tokens 不足时正文会被挤空
        Object reasoning = map.get("reasoning_content");
        if (reasoning instanceof String reasonText && !reasonText.isBlank()) {
            throw new BusinessException("模型只输出了思考过程（正文被占满），请增大 max_tokens 或简化识别要求");
        }
        // 都取不到就返回 null，由调用方报「未返回任何内容」
        return null;
    }

    /** 智谱等视觉模型对 max_tokens 有额外上限，按模型名动态选择 */
    private int visionMaxTokens(String model) {
        if (model == null) return 1024;
        String lower = model.toLowerCase();
        // 智谱 glm-4v / 4.6v / 4.5v / 5.3 系列的上限都是 1024，超限会直接报错，这里按模型名统一压到 1024
        if (lower.contains("glm-4v") || lower.contains("glm-4.6v") || lower.contains("glm-4.5v") || lower.contains("glm-5.3")) {
            return 1024;
        }
        // 其它厂商/模型没有这个限制，给 2048 留出足够正文长度
        return 2048;
    }

    /** 把响应原文解析成 Map；解析失败时把原文片段写进提示，管理员能直接看到厂商回了什么 */
    private Map<?, ?> parseJson(String raw) {
        if (raw == null || raw.isBlank()) throw new BusinessException("视觉模型返回空内容");
        try {
            return JSON.parseObject(raw, Map.class);
        } catch (Exception exception) {
            log.warn("视觉模型返回非 JSON 内容：{}", raw.length() > 500 ? raw.substring(0, 500) : raw);
            throw new BusinessException("视觉模型返回内容不是 JSON（可能返回了文件或异常页）：" + brief(raw));
        }
    }

    /** 截断并压平空白，用于把厂商响应安全地展示在错误提示里 */
    private String brief(String value) {
        if (value == null || value.isBlank()) return "（空响应体）";
        String text = value.replaceAll("\\s+", " ").trim();
        return text.length() > 200 ? text.substring(0, 200) + "…" : text;
    }

    // ==================== 通用工具 ====================

    /** 按 setting_key 写入 aoa_system_setting，已有键只更新值、展示名和更新人。 */
    private void upsert(String key, String value, Long userId) {
        // 展示名从白名单取，白名单没有就用 key 本身；备注固定空串
        // ? 依次是 setting_key、setting_value、setting_name、remark、update_by
        jdbcTemplate.update("INSERT INTO aoa_system_setting(setting_key, setting_value, setting_group, setting_name, remark, update_by) " +
                        "VALUES (?, ?, 'AI', ?, ?, ?) ON DUPLICATE KEY UPDATE setting_value = VALUES(setting_value), " +
                        "setting_group = 'AI', setting_name = VALUES(setting_name), update_by = VALUES(update_by)",
                key, value, SETTING_NAMES.getOrDefault(key, key), "", userId);
    }

    /** 一次查出 AI 分组配置，键 setting_key、值 setting_value；视觉配置读取用。 */
    private Map<String, String> settings() {
        return jdbcTemplate.query(
                "SELECT setting_key, setting_value FROM aoa_system_setting WHERE setting_group = 'AI'",
                rs -> {
                    // setting_key/setting_value 两列拼成 Map，配置读取统一走这里
                    Map<String, String> values = new LinkedHashMap<>();
                    while (rs.next()) values.put(rs.getString(1), rs.getString(2));
                    return values;
                });
    }

    /** 规整接口地址：去空白和末尾 /，校验长度与 http(s) 前缀。 */
    private String normalizeUrl(String value) {
        String url = value == null ? "" : value.trim();
        // 末尾斜杠全部去掉，调用处统一自己拼 /chat/completions，避免出现双斜杠
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        if (url.length() > 500) throw new BusinessException("接口地址不能超过 500 个字符");
        if (!url.isBlank() && !url.startsWith("http://") && !url.startsWith("https://")) {
            throw new BusinessException("接口地址必须是有效的 HTTP(S) 地址");
        }
        return url;
    }

    /** 把入参解析成整数并卡在 [min,max] 区间；非数字或越界都抛同一条提示。 */
    private int range(Object value, int min, int max, String message) {
        int parsed;
        try {
            parsed = Integer.parseInt(String.valueOf(value).trim());
        } catch (Exception ignored) {
            // 非数字也按参数越界处理，统一抛调用方给的提示
            throw new BusinessException(message);
        }
        if (parsed < min || parsed > max) throw new BusinessException(message);
        return parsed;
    }

    /** 密钥脱敏：只回传末四位，长度不足 4 位全部打码。 */
    private String hint(String secret) {
        String value = secret.trim();
        // 只留末四位；太短的密钥全部打码，防止被反推
        return value.length() <= 4 ? "****" : "****" + value.substring(value.length() - 4);
    }

    /** 取异常里能展示给用户的一句话；异常没有 message 时给兜底文案。 */
    private String rootMessage(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? "服务暂时不可用" : message;
    }

    /** 取配置值并去空格：settings 的键是配置项名（如 ai.vision.model），查不到按空串处理。 */
    private static String value(Map<String, String> settings, String key) {
        String value = settings.get(key);
        return value == null ? "" : value.trim();
    }

    /** 读布尔配置：键缺失或为空白时用 fallback（默认值），否则按 true/false 解析。 */
    private static boolean bool(Map<String, String> settings, String key, boolean fallback) {
        String value = settings.get(key);
        return value == null || value.isBlank() ? fallback : Boolean.parseBoolean(value.trim());
    }

    /** 读整数配置：缺失、空白或不是数字时都用 fallback，避免一条脏配置让视觉功能整体不可用。 */
    private static int integer(Map<String, String> settings, String key, int fallback) {
        try {
            return Integer.parseInt(value(settings, key));
        } catch (Exception ignored) {
            return fallback;
        }
    }

    /** 把任意值转成去空格字符串，null 当空串，用于拼提示词与返回摘要。 */
    private String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    /** 视觉配置快照；ready 表示地址、密钥、模型三项都非空，可以真正发起调用。 */
    public record VisionConfig(boolean enabled, String baseUrl, String apiKey, String model, int maxImageMb) {
        public boolean ready() {
            return !baseUrl.isBlank() && !apiKey.isBlank() && !model.isBlank();
        }
    }
}
