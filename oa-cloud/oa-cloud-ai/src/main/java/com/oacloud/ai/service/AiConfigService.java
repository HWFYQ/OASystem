package com.oacloud.ai.service;

import com.oacloud.ai.config.AiModelProperties;
import com.oacloud.ai.dto.AiConfigRequest;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import cn.hutool.json.JSONUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * AI 模型配置服务：读写 aoa_system_setting 中 setting_group='AI' 的配置项。
 *
 * <p>数据库没有配置或配置非法时，回退到 application.yml / 环境变量里的默认值；
 * API Key 只以脱敏形式返回前端，保存配置会写一条 aoa_audit 审计。</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AiConfigService {

    // 只有系统管理员能修改 AI 配置，普通用户调用会抛业务异常
    public static final String MANAGE_PERMISSION = "system:ai:manage";
    // 当前只支持 OpenAI Chat Completions 兼容协议（智谱 GLM 等）
    private static final Set<String> PROVIDERS = Set.of("OPENAI_COMPATIBLE");
    // 前端展示“上次保存时间”用的格式
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    // 参数元数据：setting_key -> 中文名/说明，保存时写 remark，也用来拒绝未知键
    private static final Map<String, SettingDefinition> DEFINITIONS = definitions();

    /** 直接读写 aoa_system_setting 的 AI 分组配置 */
    private final JdbcTemplate jdbcTemplate;
    /** 权限校验：读写配置都需要 system:ai:manage */
    private final PermissionGuard permissionGuard;
    /** 配置文件里的兜底默认值：数据库没有对应配置时用它，保证开箱可用 */
    private final AiModelProperties defaults;

    /** 读取当前生效的 AI 配置；API Key 只返回“是否已配置 + 后四位”，不返回明文。 */
    public Map<String, Object> getConfig(Long userId) {
        // 没配 system:ai:manage 权限直接抛业务异常，连读配置都不允许
        permissionGuard.require(userId, MANAGE_PERMISSION);
        // 合并数据库配置与默认值，并做一次整体校验
        RuntimeConfig config = runtimeConfig();
        Map<String, Object> result = new LinkedHashMap<>();
        // enabled：AI 总开关，关掉后所有入口直接拒绝
        result.put("enabled", config.enabled());
        // provider：服务商标识（如 openai/deepseek），前端显示为下拉选项
        result.put("provider", config.provider());
        // baseUrl：接口根地址，实际请求会拼 /chat/completions
        result.put("baseUrl", config.baseUrl());
        // model：模型名，决定回答能力与计费
        result.put("model", config.model());
        // temperature：采样温度，越低越稳定
        result.put("temperature", config.temperature());
        // maxTokens：单次回答的最大 token 数，防止一次生成过长
        result.put("maxTokens", config.maxTokens());
        // timeoutSeconds：单次请求超时秒数，超时按失败处理不重试
        result.put("timeoutSeconds", config.timeoutSeconds());
        // historyMessageCount：拼提示词时带多少条历史消息
        result.put("historyMessageCount", config.historyMessageCount());
        // maskSensitive：是否对手机号/身份证等做脱敏后再入库与送模型
        result.put("maskSensitive", config.maskSensitive());
        // systemPrompt：管理员自定义的系统提示词，追加在内置人设之后
        // 只告诉前端“Key 有没有配”，避免把明文密钥下发到浏览器
        result.put("apiKeyConfigured", config.apiKey() != null && !config.apiKey().isBlank());
        // apiKeyHint：脱敏提示，形如 ****a1b2，只留后四位够管理员认出是哪把 Key
        result.put("apiKeyHint", secretHint(config.apiKey()));
        // apiKeySource：Key 取自哪里（DATABASE / ENVIRONMENT / NONE），排查“页面配了却不生效”时看它
        result.put("apiKeySource", apiKeySource());
        // ready=false 时前端提示“请先完成 AI 配置”
        result.put("ready", config.ready());
        result.put("updatedAt", lastUpdatedAt());
        return result;
    }

    /** 保存 AI 配置：与旧值合并、校验后逐项 upsert，最后记一条审计。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> save(AiConfigRequest request, Long userId) {
        // 管理权限校验
        permissionGuard.require(userId, MANAGE_PERMISSION);
        if (request == null) throw new BusinessException("AI 配置不能为空");
        // current 是库里的旧值：前端没传的字段沿用旧值，避免把未修改项清空
        RuntimeConfig current = runtimeConfig();
        RuntimeConfig next = resolve(request, current);

        // 转成 setting_key -> 文本值，统一走 upsert 落库
        // setting_value 是 varchar，布尔/数值都要先 String.valueOf 转成字符串再写
        Map<String, String> values = new LinkedHashMap<>();
        values.put("ai.enable", String.valueOf(next.enabled()));
        values.put("ai.provider", next.provider());
        values.put("ai.baseUrl", next.baseUrl());
        values.put("ai.model", next.model());
        values.put("ai.temperature", String.valueOf(next.temperature()));
        values.put("ai.maxTokens", String.valueOf(next.maxTokens()));
        values.put("ai.timeoutSeconds", String.valueOf(next.timeoutSeconds()));
        values.put("ai.historyMessageCount", String.valueOf(next.historyMessageCount()));
        values.put("ai.maskSensitive", String.valueOf(next.maskSensitive()));
        values.put("ai.systemPrompt", next.systemPrompt());
        // Key 三种情况：clearApiKey 主动清空；传了新值才覆盖；都不传则保持原值
        if (Boolean.TRUE.equals(request.clearApiKey())) {
            values.put("ai.apiKey", "");
        } else if (request.apiKey() != null && !request.apiKey().isBlank()) {
            values.put("ai.apiKey", request.apiKey().trim());
        }

        // 逐项写入配置表（存在则更新，不存在则插入）
        values.forEach((key, value) -> upsert(key, value, userId));
        // 审计只记 apiKeyChanged 布尔值，不写 Key 明文；最后回读一次返回脱敏后的配置
        recordConfigChange(userId, next, values.containsKey("ai.apiKey"));
        return getConfig(userId);
    }

    /** 合并数据库配置与默认值得到运行配置；数据库值非法时降级为默认配置，保证 AI 不至于整体不可用。 */
    public RuntimeConfig runtimeConfig() {
        Map<String, String> stored = storedValues();
        // 数据库里的 Key 优先；没配则用 yml / 环境变量里的默认 Key
        String databaseKey = stored.get("ai.apiKey");
        String fallbackKey = defaults.apiKey() == null ? "" : defaults.apiKey().trim();
        String apiKey = databaseKey != null && !databaseKey.isBlank() ? databaseKey.trim() : fallbackKey;
        // 每个字段独立兜底：配置表里没有该键时用第二个参数
        RuntimeConfig config = new RuntimeConfig(
                // ai.enable：总开关，缺省开启
                bool(stored, "ai.enable", true),
                // ai.provider：服务商标识，默认 OpenAI 兼容协议
                text(stored, "ai.provider", "OPENAI_COMPATIBLE"),
                // ai.baseUrl：接口根地址，库里没有就用 yml 默认值，再兜底智谱公开地址
                text(stored, "ai.baseUrl", defaultText(defaults.baseUrl(), "https://open.bigmodel.cn/api/paas/v4")),
                // apiKey：上面已算好（库优先、yml 兜底）
                apiKey,
                // ai.model：模型名，默认 glm-4-flash，便宜且够用
                text(stored, "ai.model", defaultText(defaults.model(), "glm-4-flash")),
                // ai.temperature：默认 0.3，偏稳定，避免办公场景胡说
                decimal(stored, "ai.temperature", defaultDouble(defaults.temperature(), 0.3)),
                // ai.maxTokens：单次输出上限，默认 2048
                integer(stored, "ai.maxTokens", defaultInteger(defaults.maxTokens(), 2048)),
                // ai.timeoutSeconds：请求超时，默认 60 秒
                integer(stored, "ai.timeoutSeconds", 60),
                // ai.historyMessageCount：带入的历史消息条数，默认 12 条
                integer(stored, "ai.historyMessageCount", 12),
                // ai.maskSensitive：敏感信息脱敏，默认开启
                bool(stored, "ai.maskSensitive", true),
                // ai.systemPrompt：管理员自定义提示词，默认空
                text(stored, "ai.systemPrompt", "")
        );
        try {
            return validate(config);
        } catch (BusinessException exception) {
            log.warn("AI 数据库配置无效，回退到默认运行配置: {}", exception.getMessage());
            // 兜底配置仍沿用已经解析出的 apiKey
            return defaultRuntimeConfig(apiKey);
        }
    }

    /** 测试连通性时用：把页面上的临时修改合并到当前配置，但不落库。 */
    public RuntimeConfig resolveForTest(AiConfigRequest request) {
        RuntimeConfig current = runtimeConfig();
        if (request == null) return current;
        return resolve(request, current);
    }

    /** 把请求里非 null 的字段覆盖到旧配置上；null 表示“这次不改”，从而支持前端只提交部分字段。 */
    private RuntimeConfig resolve(AiConfigRequest request, RuntimeConfig current) {
        // Key 三种情况：主动清空 / 传了新值 / 保持旧值
        String apiKey = current.apiKey();
        if (Boolean.TRUE.equals(request.clearApiKey())) apiKey = "";
        else if (request.apiKey() != null && !request.apiKey().isBlank()) apiKey = request.apiKey().trim();
        // 其余字段：请求里有值就覆盖，null 则沿用 current
        return validate(new RuntimeConfig(
                // 总开关：请求没传就沿用当前值
                request.enabled() == null ? current.enabled() : request.enabled(),
                // 服务商：空白视为未修改
                nullableText(request.provider(), current.provider()),
                // 接口地址：空白视为未修改
                nullableText(request.baseUrl(), current.baseUrl()),
                // 密钥：上面已按"清空/更新/保留"三种情况算好
                apiKey,
                // 模型名：空白视为未修改
                nullableText(request.model(), current.model()),
                // 温度：null 沿用，注意 0 是合法值不能用判空之外的方式判断
                request.temperature() == null ? current.temperature() : request.temperature(),
                // 最大 token：null 沿用
                request.maxTokens() == null ? current.maxTokens() : request.maxTokens(),
                // 超时秒数：null 沿用
                request.timeoutSeconds() == null ? current.timeoutSeconds() : request.timeoutSeconds(),
                // 历史消息条数：null 沿用
                request.historyMessageCount() == null ? current.historyMessageCount() : request.historyMessageCount(),
                // 敏感信息脱敏开关：null 沿用
                request.maskSensitive() == null ? current.maskSensitive() : request.maskSensitive(),
                // 自定义提示词：null 沿用，传空串表示主动清空
                request.systemPrompt() == null ? current.systemPrompt() : request.systemPrompt().trim()
        ));
    }

    /** 统一校验并规范化配置：服务商白名单、URL 形态、模型名长度、各数值范围。 */
    private RuntimeConfig validate(RuntimeConfig config) {
        // 服务商统一转大写再比对，避免前端传小写被误判
        String provider = config.provider().trim().toUpperCase(Locale.ROOT);
        if (!PROVIDERS.contains(provider)) throw new BusinessException("不支持的 AI 服务商");
        // 去掉末尾 /，拼 /chat/completions 时不会出现双斜杠
        String baseUrl = normalizeBaseUrl(config.baseUrl());
        String model = config.model() == null ? "" : config.model().trim();
        // 模型名不能为空且不超过 100 字符：空值请求必然失败，超长值多为脏数据
        if (model.isEmpty() || model.length() > 100) throw new BusinessException("模型名称需为 1-100 个字符");
        if (config.apiKey() != null && config.apiKey().length() > 1000) throw new BusinessException("API Key 长度不能超过 1000 个字符");
        // 温度是 0-2 的小数；null 也算非法，保存时必须能确定一个值
        if (config.temperature() == null || config.temperature() < 0 || config.temperature() > 2) {
            throw new BusinessException("随机性参数需在 0-2 之间");
        }
        // 各数值项统一用 range 校验，message 直接返回给前端
        range(config.maxTokens(), 128, 8192, "最大输出 Token 需在 128-8192 之间");
        range(config.timeoutSeconds(), 5, 120, "请求超时需在 5-120 秒之间");
        range(config.historyMessageCount(), 2, 40, "上下文消息数需在 2-40 条之间");
        String prompt = config.systemPrompt() == null ? "" : config.systemPrompt().trim();
        if (prompt.length() > 2000) throw new BusinessException("补充提示词不能超过 2000 个字符");
        // 返回规范化后的新对象：provider 大写、URL 去斜杠、prompt 去空格
        return new RuntimeConfig(config.enabled(), provider, baseUrl, config.apiKey(), model,
                config.temperature(), config.maxTokens(), config.timeoutSeconds(),
                config.historyMessageCount(), config.maskSensitive(), prompt);
    }

    /** 规范化接口地址：去掉末尾斜杠，并要求是干净的 http(s) 地址（不允许带账号、query、锚点）。 */
    private String normalizeBaseUrl(String value) {
        // 末尾可能有一个或多个 /，全部去掉
        String normalized = value == null ? "" : value.trim();
        while (normalized.endsWith("/")) normalized = normalized.substring(0, normalized.length() - 1);
        // 只接受 http/https 且必须有 host；带 userInfo/query/fragment 的地址一律拒绝，防止把密钥拼进 URL
        try {
            URI uri = URI.create(normalized);
            // 四个条件任意一个成立就拒绝：协议必须是 http/https（否则不是模型接口）、必须有 host、
            // 不允许 userInfo（user:pass@ 形式）、不允许 query/fragment（防止把参数或密钥拼进地址）
            if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException exception) {
            // URI.create 对非法字符串抛 IllegalArgumentException，这里统一转成业务异常
            throw new BusinessException("接口地址必须是有效的 HTTP(S) 地址");
        }
        // 长度兜底，避免超长字符串写进配置表
        if (normalized.length() > 500) throw new BusinessException("接口地址不能超过 500 个字符");
        return normalized;
    }

    /** 一次性读出 AI 分组的全部配置项转成 Map；读库失败返回空 Map，后续会走默认值。 */
    private Map<String, String> storedValues() {
        try {
            // 一次查出 AI 分组的所有键值；列号从 1 开始，1=setting_key，2=setting_value
            return jdbcTemplate.query("SELECT setting_key, setting_value FROM aoa_system_setting WHERE setting_group = 'AI'",
                    rs -> {
                        Map<String, String> values = new LinkedHashMap<>();
                        // 逐行读结果集：getString(1)=setting_key，getString(2)=setting_value
                        while (rs.next()) values.put(rs.getString(1), rs.getString(2));
                        return values;
                    });
        } catch (Exception exception) {
            // 配置表不可用时不能阻断 AI 调用，记日志后按空配置（全默认值）处理
            log.warn("读取 AI 数据库配置失败，按默认配置处理", exception);
            return new LinkedHashMap<>();
        }
    }

    /** 写入单个配置项：不存在则 INSERT，存在则 ON DUPLICATE KEY UPDATE。 */
    private void upsert(String key, String value, Long userId) {
        // 只允许 DEFINITIONS 里登记过的键，防止前端塞入任意配置
        SettingDefinition definition = DEFINITIONS.get(key);
        if (definition == null) throw new BusinessException("不支持的 AI 参数: " + key);
        // ? 依次是 setting_key、setting_value、setting_name、remark、update_by
        jdbcTemplate.update("INSERT INTO aoa_system_setting(setting_key, setting_value, setting_group, setting_name, remark, update_by) " +
                        "VALUES (?, ?, 'AI', ?, ?, ?) ON DUPLICATE KEY UPDATE setting_value = VALUES(setting_value), " +
                        "setting_group = 'AI', setting_name = VALUES(setting_name), remark = VALUES(remark), update_by = VALUES(update_by)",
                key, value, definition.name(), definition.remark(), userId);
    }

    /** 记一条“修改 AI 配置”审计；审计失败只打日志，不影响保存结果。 */
    private void recordConfigChange(Long userId, RuntimeConfig config, boolean apiKeyChanged) {
        try {
            // extra 只放服务商/模型/启用状态/是否改过 Key，绝不放 Key 明文
            Map<String, Object> extra = new LinkedHashMap<>();
            extra.put("provider", config.provider());
            extra.put("model", config.model());
            extra.put("enabled", config.enabled());
            extra.put("apiKeyChanged", apiKeyChanged);
            // INSERT ... SELECT 从 aoa_user 取 user_name；两个 ? 分别是 extra JSON 和 userId
            jdbcTemplate.update("INSERT INTO aoa_audit(audit_type, user_id, user_name, title, model, url, status, extra, create_time) " +
                            "SELECT 'OPERATION', user_id, user_name, '修改AI配置', 'ai', '/api/ai/admin/config', 1, ?, NOW() " +
                            "FROM aoa_user WHERE user_id = ?",
                    JSONUtil.toJsonStr(extra), userId);
        } catch (Exception exception) {
            // 审计失败不能影响配置保存，吞掉异常只打日志
            log.warn("保存 AI 配置审计记录失败", exception);
        }
    }

    /** 返回 API Key 的来源：DATABASE（页面配过）/ ENVIRONMENT（yml 或环境变量）/ NONE。 */
    private String apiKeySource() {
        try {
            // 数据库里有非空值就以数据库为准
            String stored = jdbcTemplate.query("SELECT setting_value FROM aoa_system_setting WHERE setting_key = 'ai.apiKey'",
                    rs -> rs.next() ? rs.getString(1) : null);
            if (stored != null && !stored.isBlank()) return "DATABASE";
        } catch (Exception exception) {
            // 读库失败时退回看默认配置：defaults.configured() 由 AiModelProperties 判断
            log.warn("读取 AI API Key 来源失败，按环境变量来源处理", exception);
        }
        return defaults.configured() ? "ENVIRONMENT" : "NONE";
    }

    /** 取 AI 分组配置的最后更新时间，供前端显示“上次保存于 …”；没有记录返回 null。 */
    private String lastUpdatedAt() {
        try {
            // MAX(update_time) 取该分组最新一条
            Timestamp value = jdbcTemplate.query("SELECT MAX(update_time) FROM aoa_system_setting WHERE setting_group = 'AI'",
                    rs -> rs.next() ? rs.getTimestamp(1) : null);
            // Timestamp 先转 LocalDateTime，再按 yyyy-MM-dd HH:mm:ss 格式化
            return value == null ? null : value.toLocalDateTime().format(TIME_FORMATTER);
        } catch (Exception exception) {
            log.warn("读取 AI 配置更新时间失败", exception);
            return null;
        }
    }

    /** 数据库配置不可用时的兜底配置：全部取 yml / 环境变量默认值，保证 AI 仍可尝试工作。 */
    private RuntimeConfig defaultRuntimeConfig(String apiKey) {
        // 兜底时默认启用；Key 仍用传入值（可能为空，ready() 会返回 false）
        return new RuntimeConfig(
                true,
                "OPENAI_COMPATIBLE",
                defaultText(defaults.baseUrl(), "https://open.bigmodel.cn/api/paas/v4"),
                apiKey == null ? "" : apiKey.trim(),
                defaultText(defaults.model(), "glm-4-flash"),
                defaultDouble(defaults.temperature(), 0.3),
                defaultInteger(defaults.maxTokens(), 2048),
                // 60 秒超时、12 条历史消息是演示环境的保守值
                60,
                12,
                true,
                ""
        );
    }

    /** 生成密钥提示：只保留后 4 位，长度不足 4 位时统一显示 ****。 */
    private String secretHint(String secret) {
        if (secret == null || secret.isBlank()) return "";
        String value = secret.trim();
        return value.length() <= 4 ? "****" : "****" + value.substring(value.length() - 4);
    }

    /** 数值范围校验，越界或 null 抛业务异常；message 是给前端看的提示。 */
    private static void range(Integer value, int min, int max, String message) {
        if (value == null || value < min || value > max) throw new BusinessException(message);
    }

    /** 请求字段为 null 表示“不修改”，返回旧值；否则去掉首尾空格。 */
    private static String nullableText(String value, String fallback) {
        return value == null ? fallback : value.trim();
    }

    /** 从配置 Map 读文本；缺失或空白用 fallback。 */
    private static String text(Map<String, String> values, String key, String fallback) {
        String value = values.get(key);
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    /** 从配置 Map 读布尔；缺失或空白用 fallback。 */
    private static boolean bool(Map<String, String> values, String key, boolean fallback) {
        String value = values.get(key);
        return value == null || value.isBlank() ? fallback : Boolean.parseBoolean(value);
    }

    /** 从配置 Map 读整数；解析失败（如脏数据）用 fallback。 */
    private static int integer(Map<String, String> values, String key, int fallback) {
        try { return Integer.parseInt(values.get(key)); }
        catch (Exception ignored) { return fallback; }
    }

    /** 从配置 Map 读小数；解析失败用 fallback。 */
    private static double decimal(Map<String, String> values, String key, double fallback) {
        try { return Double.parseDouble(values.get(key)); }
        catch (Exception ignored) { return fallback; }
    }

    /** 默认配置值兜底：null 或空白时用 fallback。 */
    private static String defaultText(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    /** 默认 Integer 兜底：null 时用 fallback。 */
    private static int defaultInteger(Integer value, int fallback) { return value == null ? fallback : value; }
    /** 默认 Double 兜底：null 时用 fallback。 */
    private static double defaultDouble(Double value, double fallback) { return value == null ? fallback : value; }

    /** 参数元数据表：key -> 中文名+说明；既用于保存时写 remark，也用来拒绝未知 key。 */
    private static Map<String, SettingDefinition> definitions() {
        Map<String, SettingDefinition> result = new LinkedHashMap<>();
        // 顺序与前端表单一致，便于排查配置项
        result.put("ai.enable", new SettingDefinition("启用 AI 助手", "关闭后所有 AI 对话请求将被后端拒绝"));
        result.put("ai.provider", new SettingDefinition("AI 服务商", "固定为 OPENAI_COMPATIBLE（智谱 GLM / 其他兼容 Chat Completions 的服务商）"));
        result.put("ai.baseUrl", new SettingDefinition("接口地址", "兼容 Chat Completions 的服务根地址"));
        result.put("ai.apiKey", new SettingDefinition("API Key", "服务端调用凭证，接口仅返回脱敏状态"));
        result.put("ai.model", new SettingDefinition("模型名称", "实际请求使用的模型标识"));
        result.put("ai.temperature", new SettingDefinition("随机性", "生成结果的随机性参数"));
        result.put("ai.maxTokens", new SettingDefinition("最大输出 Token", "单次回答的最大输出长度"));
        result.put("ai.timeoutSeconds", new SettingDefinition("请求超时", "调用模型服务的超时秒数"));
        result.put("ai.historyMessageCount", new SettingDefinition("上下文消息数", "随请求发送的最近历史消息数量"));
        result.put("ai.maskSensitive", new SettingDefinition("敏感信息脱敏", "发送前自动遮蔽手机号与身份证号"));
        result.put("ai.systemPrompt", new SettingDefinition("补充提示词", "追加到内置办公安全提示词之后"));
        return result;
    }

    /** 单个配置项的中文名和说明。 */
    private record SettingDefinition(String name, String remark) { }

    /** 运行时配置快照；record 的字段顺序与上面的构造调用一一对应。 */
    public record RuntimeConfig(boolean enabled, String provider, String baseUrl, String apiKey, String model,
                                Double temperature, Integer maxTokens, Integer timeoutSeconds,
                                Integer historyMessageCount, boolean maskSensitive, String systemPrompt) {
        // 只有“已启用 + Key 非空”才算配置完整，前端据此显示可用状态
        public boolean ready() { return enabled && apiKey != null && !apiKey.isBlank(); }
        // OpenAI 兼容协议固定拼接 /chat/completions
        public String completionsUrl() { return baseUrl + "/chat/completions"; }
    }
}
