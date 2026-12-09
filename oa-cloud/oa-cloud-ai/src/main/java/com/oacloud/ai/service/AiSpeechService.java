package com.oacloud.ai.service;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 语音转写（ASR）。
 *
 * <p>与文本模型分开配置：语音走 OpenAI 兼容的 {@code /audio/transcriptions} 端点，
 * 和 Chat Completions 不是一套模型，所以单独配 baseUrl / model / apiKey。</p>
 *
 * <p><b>音频不落库</b>：前端直接传 base64，后端只把转写结果返回，
 * 与图片识别一致，避免占用存储与产生隐私数据。</p>
 *
 * <p>未配置语音模型时接口会明确提示，不会静默失败。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiSpeechService {

    // 配置白名单：键是 aoa_system_setting.setting_key，值是管理页展示名；
    // upsert 只用这张表校验，不在表里的 key 一律拒绝，防止前端写进无关配置
    private static final Map<String, String> SETTING_NAMES = Map.of(
            // 总开关：为 false 时 transcribe 直接提示「未启用」
            "ai.speech.enabled", "启用AI语音转写",
            // 语音接口根地址，调用时后面拼 /audio/transcriptions
            "ai.speech.baseUrl", "语音模型接口地址",
            // 作为 multipart 里的 model 字段传给上游
            "ai.speech.model", "语音模型名称",
            // 调用时放在 Authorization: Bearer 后面，只存库不回传明文
            "ai.speech.apiKey", "语音模型API Key");

    /** 单次转写音频大小上限（base64 解码后） */
    private static final long MAX_AUDIO_BYTES = 10L * 1024 * 1024;
    /** 允许转写的音频扩展名：只认这几种，其余格式直接拒绝，避免上游模型报格式错误 */
    private static final List<String> ALLOWED_EXT = List.of("wav", "mp3", "m4a", "mp4", "webm", "ogg", "flac", "aac");

    /** 直接读写 aoa_system_setting 的 AI 分组（语音模型配置） */
    private final JdbcTemplate jdbcTemplate;
    /** 权限校验：转写按 ai:speech:transcribe，配置读写按 system:ai:manage */
    private final PermissionGuard permissionGuard;

    // ==================== 语音转写 ====================

    /** 把前端传来的 base64 音频转写成文字，返回识别文本、模型、语言与耗时。 */
    public Map<String, Object> transcribe(Long userId, Map<String, Object> params) {
        // 权限点 ai:speech:transcribe 决定谁能调用语音转写，没有该权限直接拒绝
        permissionGuard.require(userId, "ai:speech:transcribe");
        // config()：把配置表里的语音配置与默认值合并成一份只读快照，下面只读这个快照
        SpeechConfig config = config();
        // 先卡开关和配置完整性：地址/密钥/模型缺一项就提前报错，不带着空配置去请求上游
        if (!config.enabled()) throw new BusinessException("AI 语音转写未启用");
        if (!config.ready()) throw new BusinessException("语音模型尚未完成配置，请联系系统管理员");

        // params 是前端 JSON：audio 为 base64 音频，fileName 用来判断格式，language 缺省按中文
        String audio = text(params == null ? null : params.get("audio"));
        String fileName = text(params == null ? null : params.get("fileName"));
        String language = text(params == null ? null : params.get("language"));
        if (language.isBlank()) language = "zh";

        // 先解码再按字节数卡上限，避免 base64 长度（约 4/3 膨胀）绕过体积校验
        byte[] bytes = decodeAudio(audio);
        if (bytes.length == 0) throw new BusinessException("音频内容为空");
        if (bytes.length > MAX_AUDIO_BYTES) {
            throw new BusinessException("音频不能超过 " + (MAX_AUDIO_BYTES / 1024 / 1024) + " MB");
        }
        // 没传文件名时按 wav 处理；扩展名必须在白名单内，防止把非音频文件发给上游
        if (fileName.isBlank()) fileName = "audio.wav";
        String ext = extension(fileName);
        if (!ALLOWED_EXT.contains(ext)) {
            throw new BusinessException("不支持的音频格式：" + ext + "，支持 " + String.join("、", ALLOWED_EXT));
        }

        // 后端自己计时，前端拿 durationMs 就能展示这次转写花了多久
        long startedAt = System.currentTimeMillis();
        String content = callAsr(config, bytes, fileName, language);

        // 返回字段：text 识别文本，model 实际模型，language 识别语言，audioBytes 解码后的音频大小
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("text", content);
        result.put("model", config.model());
        result.put("language", language);
        result.put("durationMs", System.currentTimeMillis() - startedAt);
        result.put("audioBytes", bytes.length);
        return result;
    }

    /** 连接测试：用小段静音 WAV 验证地址、密钥与模型是否可用 */
    public Map<String, Object> test(Long userId) {
        // 连接测试属于管理动作，按 system:ai:manage 校验，和保存配置同一个权限点
        permissionGuard.require(userId, "system:ai:manage");
        SpeechConfig config = config();
        // 没有密钥/模型就没法真正调用，先返回配置不完整，不必发请求
        if (!config.ready()) throw new BusinessException("语音模型尚未完成配置");
        long startedAt = System.currentTimeMillis();
        try {
            // 用内置静音音频走一次真实转写：能返回即说明地址、密钥、模型三项都通
            callAsr(config, SILENT_WAV, "probe.wav", "zh");
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ok", true);
            result.put("model", config.model());
            result.put("durationMs", System.currentTimeMillis() - startedAt);
            return result;
        } catch (Exception e) {
            // 连接测试不向上抛异常，失败也返回 ok=false + 原因，管理页直接展示
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ok", false);
            result.put("message", e.getMessage());
            result.put("durationMs", System.currentTimeMillis() - startedAt);
            return result;
        }
    }

    // ==================== 配置 ====================

    /** 读取语音配置供管理页展示；API Key 只回传是否配置与末四位，不回传明文。 */
    public Map<String, Object> getConfig(Long userId) {
        // 读语音配置同样按 system:ai:manage 校验，避免普通用户看到接口地址与脱敏 Key
        permissionGuard.require(userId, "system:ai:manage");
        SpeechConfig config = config();
        // 返回字段：enabled 开关、baseUrl/model 当前值、apiKeyConfigured 是否已配密钥、
        // apiKeyHint 脱敏提示、ready 是否满足调用条件（前端据此决定「测试连接」能否点）
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("enabled", config.enabled());
        result.put("baseUrl", config.baseUrl());
        result.put("model", config.model());
        result.put("apiKeyConfigured", config.apiKey() != null && !config.apiKey().isBlank());
        result.put("apiKeyHint", secretHint(config.apiKey()));
        result.put("ready", config.ready());
        return result;
    }

    /** 保存语音配置：启用开关总会写，其余字段传了才覆盖，API Key 留空表示保持原值。 */
    public Map<String, Object> saveConfig(Long userId, Map<String, Object> params) {
        permissionGuard.require(userId, "system:ai:manage");
        // enabled 没传时默认 true；baseUrl/model 为 null 表示本次不修改，避免前端漏传把已有值清空
        upsert("ai.speech.enabled", String.valueOf(bool(params.get("enabled"), true)), userId);
        if (params.get("baseUrl") != null) upsert("ai.speech.baseUrl", text(params.get("baseUrl")), userId);
        if (params.get("model") != null) upsert("ai.speech.model", text(params.get("model")), userId);
        // 密钥只写不读：前端留空表示沿用旧密钥，只有填了新值才覆盖
        if (params.get("apiKey") != null && !text(params.get("apiKey")).isBlank()) {
            upsert("ai.speech.apiKey", text(params.get("apiKey")), userId);
        }
        return getConfig(userId);
    }

    /** 从 aoa_system_setting 汇总语音配置；地址/模型缺失时用默认值，密钥可回退到文本模型。 */
    private SpeechConfig config() {
        Map<String, String> stored = storedValues();
        // 语音密钥优先取 ai.speech.apiKey；没单独配就复用文本模型的 ai.apiKey（同一家服务可共用）
        String apiKey = stored.getOrDefault("ai.speech.apiKey", "");
        if (apiKey.isBlank()) apiKey = stored.getOrDefault("ai.apiKey", "");
        return new SpeechConfig(
                // 只有字符串 "true" 才算启用，其余（含未配置）都按关闭处理
                Boolean.parseBoolean(stored.getOrDefault("ai.speech.enabled", "false")),
                // 地址/模型为空时落到智谱默认值，保证填个密钥就能用
                defaultText(stored.get("ai.speech.baseUrl"), "https://open.bigmodel.cn/api/paas/v4"),
                defaultText(stored.get("ai.speech.model"), "glm-asr"),
                apiKey);
    }

    // ==================== 调用 ====================

    /** 调用 OpenAI 兼容的 /audio/transcriptions：以 multipart 提交音频、模型、语言，返回识别文本。 */
    private String callAsr(SpeechConfig config, byte[] audio, String fileName, String language) {
        // 语音文件大、转写慢：连接给 30 秒，读取给 90 秒，比普通对话的读超时更长
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(30));
        factory.setReadTimeout(Duration.ofSeconds(90));
        RestClient client = RestClient.builder().requestFactory(factory).build();

        // 上游按 multipart 文件收音频，必须带文件名，服务端靠扩展名判断音频格式
        ByteArrayResource resource = new ByteArrayResource(audio) {
            @Override
            public String getFilename() { return fileName; }
        };
        // 三个表单字段：file 音频本体、model 模型名、language 识别语言（如 zh、en）
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", resource);
        body.add("model", config.model());
        body.add("language", language);

        // POST 到语音转写端点，Authorization 用 Bearer + 配置里的密钥
        // 下面是 RestClient 的链式写法，按顺序依次是：建请求 → 设地址 → 设认证头 → 设内容类型 → 填表单 → 发请求 → 处理错误 → 取响应
        String raw = client.post()
                // uri：接口根地址 + 固定的 /audio/transcriptions 路径
                .uri(config.baseUrl() + "/audio/transcriptions")
                // header：Bearer 认证，密钥由后端从配置表读取，不经过前端
                .header("Authorization", "Bearer " + config.apiKey())
                // contentType：multipart/form-data，与下面的表单字段一一对应
                .contentType(MediaType.MULTIPART_FORM_DATA)
                // body：放入 file / model / language 三个表单字段
                .body(body)
                // retrieve()：真正发出请求，状态码交给下一步统一判断
                .retrieve()
                // onStatus：4xx/5xx 时读错误响应体，转成带状态码的业务异常
                .onStatus(HttpStatusCode::isError, (req, resp) -> {
                    // 错误响应体只截前 200 字符，避免把整页 HTML 塞进提示
                    String err = new String(resp.getBody().readAllBytes(), StandardCharsets.UTF_8);
                    throw new BusinessException("语音识别失败（HTTP " + resp.getStatusCode().value() + "）："
                            + (err.length() > 200 ? err.substring(0, 200) : err));
                })
                // body(String.class)：响应体按字符串取回，JSON 由下面自己解析
                .body(String.class);

        if (raw == null || raw.isBlank()) throw new BusinessException("语音服务返回内容为空");
        String text;
        try {
            // 标准响应是 {"text":"..."}；少数兼容服务直接返回纯文本，解析失败就按原文用
            JSONObject obj = JSON.parseObject(raw);
            text = obj == null ? null : obj.getString("text");
        } catch (Exception e) {
            text = raw.trim(); // 少数服务直接返回纯文本
        }
        if (text == null || text.isBlank()) throw new BusinessException("未能识别出有效内容，请确认音频清晰");
        return text.trim();
    }

    /** 解码 base64 音频，兼容 data URI 前缀；不是合法 base64 时转成业务提示。 */
    private byte[] decodeAudio(String audio) {
        if (audio == null || audio.isBlank()) throw new BusinessException("音频内容不能为空");
        String value = audio.trim();
        // 兼容 data:audio/xxx;base64,xxxx 与裸 base64
        int comma = value.indexOf(',');
        if (value.startsWith("data:") && comma > 0) value = value.substring(comma + 1);
        try {
            return Base64.getDecoder().decode(value);
        } catch (IllegalArgumentException e) {
            // 解码失败说明传的不是 base64，转成业务提示而不是抛 500
            throw new BusinessException("音频不是合法的 base64 内容");
        }
    }

    /** 取小写扩展名用于格式白名单判断；没有点号时返回空串。 */
    private String extension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase();
    }

    /** 一次查出 AI 分组的全部配置，键是 setting_key、值是 setting_value；查询失败按空配置处理。 */
    private Map<String, String> storedValues() {
        try {
            return jdbcTemplate.query(
                    "SELECT setting_key, setting_value FROM aoa_system_setting WHERE setting_group = 'AI'",
                    rs -> {
                        Map<String, String> values = new LinkedHashMap<>();
                        // 逐行读：getString(1)=setting_key，getString(2)=setting_value
                        while (rs.next()) values.put(rs.getString(1), rs.getString(2));
                        return values;
                    });
        } catch (Exception e) {
            // 配置表读不到不能让语音功能直接崩，降级成空 Map，后续走默认值
            log.warn("读取 AI 配置失败", e);
            // Map.of() 返回不可变空 Map，这里只当兜底数据用，不会被修改
            return Map.of();
        }
    }

    /** 按 setting_key 插入或更新一条语音配置，已有键只改值、名称和更新人。 */
    private void upsert(String key, String value, Long userId) {
        // key 必须在上面的白名单里，否则说明调用方传了不支持的参数
        String name = SETTING_NAMES.get(key);
        if (name == null) throw new BusinessException("不支持的语音参数: " + key);
        // ? 依次是 setting_key、setting_value、setting_name、remark、update_by；
        // ON DUPLICATE KEY UPDATE 命中已有 setting_key 时只更新值/展示名/更新人
        jdbcTemplate.update(
                "INSERT INTO aoa_system_setting(setting_key, setting_value, setting_group, setting_name, remark, update_by) "
                        + "VALUES (?, ?, 'AI', ?, ?, ?) ON DUPLICATE KEY UPDATE setting_value = VALUES(setting_value), "
                        + "setting_group = 'AI', setting_name = VALUES(setting_name), update_by = VALUES(update_by)",
                key, value, name, "AI语音转写配置", userId);
    }

    /** 密钥脱敏：只回传末四位；长度不足 4 位时全部打码，避免短密钥被反推。 */
    private String secretHint(String secret) {
        if (secret == null || secret.isBlank()) return "";
        String v = secret.trim();
        return v.length() <= 4 ? "****" : "****" + v.substring(v.length() - 4);
    }

    /** 读布尔配置：null 用 fallback，真布尔直接取，其余按字符串 true/false 解析。 */
    private boolean bool(Object v, boolean fallback) {
        if (v == null) return fallback;
        if (v instanceof Boolean b) return b;
        return Boolean.parseBoolean(String.valueOf(v));
    }

    /** 把任意值转成去空格字符串，null 当空串。 */
    private String text(Object v) { return v == null ? "" : String.valueOf(v).trim(); }

    /** 文本缺省值：null 或空白时用 fallback，否则返回去空格的原文。 */
    private String defaultText(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    /** 16 位单声道 8kHz 的 0.2 秒静音 WAV，仅用于连接测试 */
    private static final byte[] SILENT_WAV = buildSilentWav();

    /** 手工拼一个最小的 WAV：44 字节头 + 全零采样，得到 0.2 秒静音，供连接测试当探测音频。 */
    private static byte[] buildSilentWav() {
        // 8kHz 采样、单声道、16 位；0.2 秒 = 采样率 / 5 个采样点
        int sampleRate = 8000;
        int samples = sampleRate / 5; // 0.2s
        // 每个采样 2 字节，data 块长度 = 采样点数 × 2
        int dataSize = samples * 2;
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try {
            // RIFF 头："RIFF" + 文件总长（36 字节固定头 + 音频数据） + "WAVE"
            out.write("RIFF".getBytes(StandardCharsets.US_ASCII));
            out.write(intLe(36 + dataSize));
            out.write("WAVE".getBytes(StandardCharsets.US_ASCII));
            // fmt 子块：长度 16，格式 1 表示 PCM；随后是声道数 1 和采样率
            out.write("fmt ".getBytes(StandardCharsets.US_ASCII));
            out.write(intLe(16));
            out.write(shortLe(1));
            out.write(shortLe(1));
            out.write(intLe(sampleRate));
            // 字节率 = 采样率 × 2（16 位单声道），块对齐 2，位深 16
            out.write(intLe(sampleRate * 2));
            out.write(shortLe(2));
            out.write(shortLe(16));
            // data 子块：先写数据长度，再写全零采样，即静音
            out.write("data".getBytes(StandardCharsets.US_ASCII));
            out.write(intLe(dataSize));
            out.write(new byte[dataSize]);
        } catch (Exception ignored) {
            // 内存流不会失败；真异常就返回空数组，让连接测试走失败分支而不是启动报错
            return new byte[0];
        }
        return out.toByteArray();
    }

    /** 按小端序写 4 字节整数：WAV 头规定多字节字段低字节在前。 */
    private static byte[] intLe(int v) {
        return new byte[]{(byte) (v & 0xff), (byte) ((v >> 8) & 0xff), (byte) ((v >> 16) & 0xff), (byte) ((v >> 24) & 0xff)};
    }

    /** 按小端序写 2 字节整数，用于 WAV 头里的声道数、位深等字段。 */
    private static byte[] shortLe(int v) {
        return new byte[]{(byte) (v & 0xff), (byte) ((v >> 8) & 0xff)};
    }

    /** 语音配置快照；ready 表示密钥和模型都已配置，可以真正发起调用。 */
    private record SpeechConfig(boolean enabled, String baseUrl, String model, String apiKey) {
        boolean ready() { return apiKey != null && !apiKey.isBlank() && model != null && !model.isBlank(); }
    }
}
