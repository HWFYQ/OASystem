package com.oacloud.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.system.entity.SystemSetting;
import com.oacloud.system.mapper.SystemSettingMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** System setting definitions, validation and persistence. */
@Service
@RequiredArgsConstructor
public class SystemSettingService {

    private static final String SETTING_PERMISSION = "system:setting:manage";
    private static final String AI_PERMISSION = "system:ai:manage";
    private static final Pattern HEX_COLOR = Pattern.compile("^#[0-9a-fA-F]{6}$");

    private static final Map<String, Definition> DEFINITIONS = definitions();
    private static final Set<String> PUBLIC_KEYS = Set.of(
            "system.name", "system.copyright", "ui.preset", "ui.theme", "ui.primaryColor",
            "ui.density", "ui.sidebar.width", "login.enableRegister", "login.captcha",
            "security.sessionTimeout");
    private static final Map<String, Map<String, String>> PRESETS = presets();

    private final SystemSettingMapper systemSettingMapper;
    private final PermissionGuard permissionGuard;

    public List<SystemSetting> list(String group, Long requesterId) {
        requireReadPermission(group, requesterId);
        String normalizedGroup = normalizeGroup(group);
        LambdaQueryWrapper<SystemSetting> wrapper = new LambdaQueryWrapper<>();
        if (normalizedGroup != null) {
            wrapper.eq(SystemSetting::getSettingGroup, normalizedGroup);
        }
        wrapper.orderByAsc(SystemSetting::getSettingGroup).orderByAsc(SystemSetting::getSettingKey);

        Map<String, SystemSetting> stored = systemSettingMapper.selectList(wrapper).stream()
                .collect(Collectors.toMap(SystemSetting::getSettingKey, Function.identity(), (left, right) -> left,
                        LinkedHashMap::new));
        List<SystemSetting> result = new ArrayList<>();
        for (Definition definition : DEFINITIONS.values()) {
            if (normalizedGroup != null && !normalizedGroup.equals(definition.group())) continue;
            SystemSetting item = stored.remove(definition.key());
            result.add(item == null ? fromDefinition(definition) : item);
        }
        result.addAll(stored.values());
        result.stream()
                .filter(item -> "ai.apiKey".equals(item.getSettingKey()))
                .forEach(item -> item.setSettingValue(""));
        return result;
    }

    public Map<String, String> map(String group, Long requesterId) {
        Map<String, String> result = new LinkedHashMap<>();
        for (SystemSetting item : list(group, requesterId)) {
            result.put(item.getSettingKey(), item.getSettingValue());
        }
        return result;
    }

    /** Settings required before login. Values are intentionally limited to non-sensitive keys. */
    public Map<String, String> publicSettings() {
        Map<String, SystemSetting> stored = findByKeys(PUBLIC_KEYS);
        Map<String, String> result = new LinkedHashMap<>();
        for (String key : PUBLIC_KEYS) {
            Definition definition = DEFINITIONS.get(key);
            SystemSetting item = stored.get(key);
            result.put(key, item == null || item.getSettingValue() == null
                    ? definition.defaultValue() : item.getSettingValue());
        }
        return result;
    }

    public boolean booleanValue(String key) {
        return Boolean.parseBoolean(value(key));
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, String> save(Map<String, String> values, Long requesterId) {
        if (values == null || values.isEmpty()) return publicSettings();
        requireWritePermissions(values.keySet(), requesterId);
        persist(values, requesterId);
        return publicSettings();
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, String> applyPreset(String preset, Long requesterId) {
        permissionGuard.require(requesterId, SETTING_PERMISSION);
        String normalized = preset == null ? "" : preset.trim().toLowerCase(Locale.ROOT);
        Map<String, String> values = PRESETS.get(normalized);
        if (values == null) throw new BusinessException("未知的界面方案");
        persist(values, requesterId);
        return publicSettings();
    }

    private void persist(Map<String, String> values, Long requesterId) {
        Map<String, SystemSetting> existing = findByKeys(values.keySet());
        for (Map.Entry<String, String> entry : values.entrySet()) {
            String key = entry.getKey();
            Definition definition = DEFINITIONS.get(key);
            SystemSetting setting = existing.get(key);
            if (definition == null && setting == null) {
                throw new BusinessException("不支持的系统参数: " + key);
            }
            String normalizedValue = validate(key, entry.getValue(), definition);
            boolean insert = setting == null;
            if (insert) setting = fromDefinition(definition);
            setting.setSettingValue(normalizedValue);
            setting.setUpdateBy(requesterId);
            if (insert) systemSettingMapper.insert(setting);
            else systemSettingMapper.updateById(setting);
        }
    }

    private String value(String key) {
        Definition definition = DEFINITIONS.get(key);
        SystemSetting setting = systemSettingMapper.selectById(key);
        return setting == null || setting.getSettingValue() == null
                ? definition.defaultValue() : setting.getSettingValue();
    }

    private Map<String, SystemSetting> findByKeys(Set<String> keys) {
        if (keys.isEmpty()) return Map.of();
        return systemSettingMapper.selectList(new LambdaQueryWrapper<SystemSetting>()
                        .in(SystemSetting::getSettingKey, keys)).stream()
                .collect(Collectors.toMap(SystemSetting::getSettingKey, Function.identity()));
    }

    private void requireReadPermission(String group, Long requesterId) {
        if ("AI".equals(normalizeGroup(group))) permissionGuard.require(requesterId, AI_PERMISSION);
        else permissionGuard.require(requesterId, SETTING_PERMISSION);
    }

    private void requireWritePermissions(Set<String> keys, Long requesterId) {
        Map<String, SystemSetting> existing = findByKeys(keys);
        boolean hasAi = false;
        boolean hasSystem = false;
        for (String key : keys) {
            Definition definition = DEFINITIONS.get(key);
            SystemSetting setting = existing.get(key);
            String group = definition != null ? definition.group() : setting == null ? null : setting.getSettingGroup();
            if (group == null) throw new BusinessException("不支持的系统参数: " + key);
            if ("AI".equalsIgnoreCase(group)) hasAi = true;
            else hasSystem = true;
        }
        if (hasAi) permissionGuard.require(requesterId, AI_PERMISSION);
        if (hasSystem) permissionGuard.require(requesterId, SETTING_PERMISSION);
    }

    private String validate(String key, String value, Definition definition) {
        String normalized = value == null ? "" : value.trim();
        if (definition == null) {
            if (normalized.length() > 5000) throw new BusinessException(key + " 内容过长");
            return normalized;
        }
        return switch (key) {
            case "system.name" -> length(normalized, 2, 40, "系统名称需为 2-40 个字符");
            case "system.copyright" -> length(normalized, 0, 80, "版权信息不能超过 80 个字符");
            case "ui.preset" -> oneOf(normalized, Set.of("classic", "midnight", "efficient", "custom"), "界面方案无效");
            case "ui.theme" -> oneOf(normalized, Set.of("light", "dark"), "主题模式无效");
            case "ui.primaryColor" -> color(normalized);
            case "ui.density" -> oneOf(normalized, Set.of("comfortable", "compact"), "界面密度无效");
            case "ui.sidebar.width" -> integer(normalized, 180, 280, "侧栏宽度需在 180-280px 之间");
            case "security.sessionTimeout" -> integer(normalized, 5, 480, "会话超时需在 5-480 分钟之间");
            case "login.enableRegister", "login.captcha", "ai.enable", "ai.maskSensitive" -> bool(normalized);
            case "ai.provider" -> oneOf(normalized.toUpperCase(Locale.ROOT),
                    Set.of("DEEPSEEK", "OPENAI_COMPATIBLE"), "AI 服务商无效");
            case "ai.baseUrl" -> length(normalized, 8, 500, "AI 接口地址需为 8-500 个字符");
            case "ai.apiKey" -> length(normalized, 0, 1000, "API Key 不能超过 1000 个字符");
            case "ai.model" -> length(normalized, 1, 100, "模型名称需为 1-100 个字符");
            case "ai.temperature" -> decimal(normalized, 0, 2, "随机性参数需在 0-2 之间");
            case "ai.maxTokens" -> integer(normalized, 128, 8192, "最大输出 Token 需在 128-8192 之间");
            case "ai.timeoutSeconds" -> integer(normalized, 5, 120, "请求超时需在 5-120 秒之间");
            case "ai.historyMessageCount" -> integer(normalized, 2, 40, "上下文消息数需在 2-40 条之间");
            case "ai.systemPrompt" -> length(normalized, 0, 2000, "补充提示词不能超过 2000 个字符");
            default -> normalized;
        };
    }

    private String length(String value, int min, int max, String message) {
        if (value.length() < min || value.length() > max) throw new BusinessException(message);
        return value;
    }

    private String integer(String value, int min, int max, String message) {
        try {
            int number = Integer.parseInt(value);
            if (number < min || number > max) throw new BusinessException(message);
            return String.valueOf(number);
        } catch (NumberFormatException exception) {
            throw new BusinessException(message);
        }
    }

    private String bool(String value) {
        if (!"true".equalsIgnoreCase(value) && !"false".equalsIgnoreCase(value)) {
            throw new BusinessException("布尔参数仅支持 true 或 false");
        }
        return value.toLowerCase(Locale.ROOT);
    }

    private String decimal(String value, double min, double max, String message) {
        try {
            double number = Double.parseDouble(value);
            if (!Double.isFinite(number) || number < min || number > max) throw new BusinessException(message);
            return String.valueOf(number);
        } catch (NumberFormatException exception) {
            throw new BusinessException(message);
        }
    }

    private String color(String value) {
        if (!HEX_COLOR.matcher(value).matches()) throw new BusinessException("主题色格式无效");
        return value.toLowerCase(Locale.ROOT);
    }

    private String oneOf(String value, Set<String> candidates, String message) {
        if (!candidates.contains(value)) throw new BusinessException(message);
        return value;
    }

    private String normalizeGroup(String group) {
        return group == null || group.isBlank() ? null : group.trim().toUpperCase(Locale.ROOT);
    }

    private SystemSetting fromDefinition(Definition definition) {
        SystemSetting setting = new SystemSetting();
        setting.setSettingKey(definition.key());
        setting.setSettingValue(definition.defaultValue());
        setting.setSettingGroup(definition.group());
        setting.setSettingName(definition.name());
        setting.setRemark(definition.remark());
        return setting;
    }

    private static Map<String, Definition> definitions() {
        Map<String, Definition> values = new LinkedHashMap<>();
        add(values, "system.name", "OA 协同办公平台", "COMMON", "系统名称", "显示在登录页、侧栏与浏览器标题");
        add(values, "system.copyright", "OA System", "COMMON", "版权信息", "显示在登录页底部");
        add(values, "ui.preset", "classic", "UI", "界面方案", "当前启用的一键界面方案");
        add(values, "ui.theme", "light", "UI", "主题模式", "明亮或深色模式");
        add(values, "ui.primaryColor", "#2878f0", "UI", "品牌主色", "按钮、选中态与强调色");
        add(values, "ui.density", "comfortable", "UI", "界面密度", "舒适或紧凑布局");
        add(values, "ui.sidebar.width", "220", "UI", "侧栏宽度", "单位 px");
        add(values, "login.enableRegister", "true", "LOGIN", "开放自助注册", "关闭后隐藏注册入口并拒绝注册请求");
        add(values, "login.captcha", "true", "LOGIN", "启用图形验证码", "控制登录验证码展示与后端校验");
        add(values, "security.sessionTimeout", "60", "SECURITY", "空闲退出时间", "单位分钟，超时后退出当前页面会话");
        add(values, "ai.enable", "true", "AI", "启用 AI 助手", "控制 AI 助手能力开关");
        add(values, "ai.provider", "DEEPSEEK", "AI", "AI 服务商", "DeepSeek 或 OpenAI 兼容服务");
        add(values, "ai.baseUrl", "https://api.deepseek.com", "AI", "接口地址", "兼容 Chat Completions 的服务根地址");
        add(values, "ai.apiKey", "", "AI", "API Key", "调用凭证，读取接口不会返回明文");
        add(values, "ai.model", "deepseek-chat", "AI", "模型名称", "实际请求使用的模型标识");
        add(values, "ai.temperature", "0.3", "AI", "随机性", "范围 0-2");
        add(values, "ai.maxTokens", "2048", "AI", "最大输出 Token", "范围 128-8192");
        add(values, "ai.timeoutSeconds", "60", "AI", "请求超时", "范围 5-120 秒");
        add(values, "ai.historyMessageCount", "12", "AI", "上下文消息数", "范围 2-40 条");
        add(values, "ai.maskSensitive", "true", "AI", "敏感信息脱敏", "发送前遮蔽手机号与身份证号");
        add(values, "ai.systemPrompt", "", "AI", "补充提示词", "追加到内置办公安全提示词之后");
        return values;
    }

    private static void add(Map<String, Definition> target, String key, String value, String group,
                            String name, String remark) {
        target.put(key, new Definition(key, value, group, name, remark));
    }

    private static Map<String, Map<String, String>> presets() {
        Map<String, Map<String, String>> result = new LinkedHashMap<>();
        result.put("classic", preset("classic", "light", "#2878f0", "comfortable", "220"));
        result.put("midnight", preset("midnight", "dark", "#5b8ff9", "comfortable", "220"));
        result.put("efficient", preset("efficient", "light", "#0f9f8f", "compact", "204"));
        return result;
    }

    private static Map<String, String> preset(String preset, String theme, String primary,
                                               String density, String width) {
        Map<String, String> result = new LinkedHashMap<>();
        result.put("ui.preset", preset);
        result.put("ui.theme", theme);
        result.put("ui.primaryColor", primary);
        result.put("ui.density", density);
        result.put("ui.sidebar.width", width);
        return result;
    }

    private record Definition(String key, String defaultValue, String group, String name, String remark) {}
}
