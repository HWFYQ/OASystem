package com.oacloud.rdm.sheet.ai;

import com.oacloud.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 表格 AI 额度账本与降级开关。
 *
 * <p>额度是"团队共享 + 单人上限"双控：团队上限防超支，单人上限防一个人打光。
 * 用完不抛系统错误，只返回明确文案并让调用方降级到规则版——
 * 免费档的产品语义是"AI 是加分项，没额度系统照常干活"。</p>
 *
 * <p>模型是否可用仍由 AI 服务判（ai.enable + ai.apiKey），这里只读同一份配置做前置判断，
 * 避免每行都打到 AI 服务才发现没配 Key。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiQuotaService {

    public static final String TYPE_FIELD = "FIELD";
    public static final String TYPE_FORMULA = "FORMULA";
    public static final String TYPE_PLAN = "PLAN";

    private final JdbcTemplate jdbcTemplate;

    /* ==================== 配置 ==================== */

    public boolean enabled() {
        return "true".equalsIgnoreCase(setting("ai.enable")) && !setting("ai.apiKey").isBlank();
    }

    public String model() {
        String m = setting("ai.model");
        return m.isBlank() ? "unknown" : m;
    }

    public int monthlyQuota() {
        return intSetting("ai.monthlyQuota", 500);
    }

    public int perUserQuota() {
        return intSetting("ai.monthlyQuotaPerUser", 200);
    }

    public boolean cacheEnabled() {
        return !"false".equalsIgnoreCase(setting("ai.cacheEnabled"));
    }

    public int fieldMaxRows() {
        return intSetting("ai.fieldMaxRows", 100);
    }

    public String month() {
        return YearMonth.now().toString();
    }

    /* ==================== 用量 ==================== */

    public int globalUsed() {
        Integer used = jdbcTemplate.queryForObject(
                "SELECT IFNULL(SUM(calls), 0) FROM sheet_ai_usage WHERE month = ?", Integer.class, month());
        return used == null ? 0 : used;
    }

    public int userUsed(Long userId) {
        if (userId == null) return 0;
        Integer used = jdbcTemplate.queryForObject(
                "SELECT IFNULL(SUM(calls), 0) FROM sheet_ai_usage WHERE month = ? AND user_id = ?",
                Integer.class, month(), userId);
        return used == null ? 0 : used;
    }

    /** 前端展示用：额度、剩余、是否已降级 */
    public Map<String, Object> quota(Long userId) {
        boolean on = enabled();
        int quota = monthlyQuota();
        int used = globalUsed();
        int userQuota = perUserQuota();
        int mine = userUsed(userId);
        String reason = null;
        if (!on) reason = "未启用 AI：系统设置里 ai.enable 或 ai.apiKey 为空，当前只提供规则版能力";
        else if (quota > 0 && used >= quota) reason = "本月团队 AI 额度已用完，已降级为规则版，下月自动恢复";
        else if (userQuota > 0 && mine >= userQuota) reason = "你的本月 AI 额度已用完，已降级为规则版";

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enabled", on);
        out.put("model", model());
        out.put("month", month());
        out.put("monthlyQuota", quota);
        out.put("used", used);
        out.put("remaining", quota > 0 ? Math.max(0, quota - used) : null);
        out.put("perUserQuota", userQuota);
        out.put("userUsed", mine);
        out.put("userRemaining", userQuota > 0 ? Math.max(0, userQuota - mine) : null);
        out.put("cacheEnabled", cacheEnabled());
        out.put("fieldMaxRows", fieldMaxRows());
        out.put("degraded", reason != null);
        out.put("reason", reason);
        return out;
    }

    /**
     * 调用前校验额度。
     *
     * @param need 本次预计真实调用次数（缓存命中的行不占额度，调用方传入未命中数）
     */
    public void assertAvailable(Long userId, int need, String usageType) {
        if (!enabled()) {
            throw new BusinessException("未启用 AI：请联系管理员在系统设置里配置 ai.enable 与 ai.apiKey，当前按规则版运行");
        }
        int quota = monthlyQuota();
        int used = globalUsed();
        if (quota > 0 && used + Math.max(1, need) > quota) {
            notifyQuotaExhausted(used, quota);
            throw new BusinessException("本月 AI 额度已用完（" + used + "/" + quota + " 次），已自动降级为规则版，下月恢复");
        }
        if (userId != null) {
            int per = perUserQuota();
            int mine = userUsed(userId);
            if (per > 0 && mine + Math.max(1, need) > per) {
                throw new BusinessException("你的本月 AI 额度已用完（" + mine + "/" + per + " 次），可联系管理员或等下月恢复");
            }
        }
    }

    /** 记账：只有真实调用才计 calls，缓存命中单独计，避免额度被缓存虚耗 */
    public void record(Long userId, String usageType, int calls, int cacheHits, int chars) {
        if (userId == null || (calls <= 0 && cacheHits <= 0)) return;
        jdbcTemplate.update(
                "INSERT INTO sheet_ai_usage(month, user_id, usage_type, calls, cache_hits, chars) " +
                        "VALUES(?,?,?,?,?,?) ON DUPLICATE KEY UPDATE " +
                        "calls = calls + VALUES(calls), cache_hits = cache_hits + VALUES(cache_hits), " +
                        "chars = chars + VALUES(chars)",
                month(), userId, usageType, Math.max(0, calls), Math.max(0, cacheHits), Math.max(0, chars));
    }

    /* ==================== 内部 ==================== */

    /** 额度耗尽通知管理员：每个自然月只留一条待办，不反复打扰 */
    private void notifyQuotaExhausted(int used, int quota) {
        String month = month();
        try {
            if (month.equals(setting("ai.quotaNoticeMonth"))) return;
            Long adminId = firstAdminId();
            if (adminId != null) {
                jdbcTemplate.update(
                        "INSERT INTO aoa_task(task_title, task_describe, task_user_id, type_key, status_key, " +
                                "task_publish_time, task_end_time, task_is_cancel, tick) " +
                                "VALUES(?,?,?,'305','30',NOW(),DATE_ADD(CURDATE(), INTERVAL 7 DAY),0,0)",
                        "表格 AI 额度已用完（" + used + "/" + quota + " 次）",
                        "本月 AI 调用已达上限，系统已自动降级为规则版：AI 字段停止生成、自然语言生成公式关闭、"
                                + "计划体检走规则版。下月 1 日自动恢复；如需提高额度，改系统设置 ai.monthlyQuota。",
                        adminId);
            }
            jdbcTemplate.update(
                    "INSERT INTO aoa_system_setting(setting_key, setting_value, setting_group, setting_name) " +
                            "VALUES('ai.quotaNoticeMonth', ?, 'AI', 'AI 额度用完通知月份') " +
                            "ON DUPLICATE KEY UPDATE setting_value = VALUES(setting_value)", month);
        } catch (Exception e) {
            // 通知失败不影响主流程：额度已经拦住了，通知只是提醒
            log.warn("[sheet] AI 额度耗尽通知失败：{}", e.getMessage());
        }
    }

    private Long firstAdminId() {
        List<Long> ids = jdbcTemplate.queryForList(
                "SELECT ur.user_id FROM aoa_user_role ur JOIN aoa_role_ r ON r.role_id = ur.role_id " +
                        "WHERE r.role_code = 'SYS_ADMIN' ORDER BY ur.user_id LIMIT 1", Long.class);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private String setting(String key) {
        List<String> values = jdbcTemplate.queryForList(
                "SELECT setting_value FROM aoa_system_setting WHERE setting_key = ?", String.class, key);
        return values.isEmpty() || values.get(0) == null ? "" : values.get(0).trim();
    }

    private int intSetting(String key, int fallback) {
        try {
            String v = setting(key);
            return v.isBlank() ? fallback : Integer.parseInt(v);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
