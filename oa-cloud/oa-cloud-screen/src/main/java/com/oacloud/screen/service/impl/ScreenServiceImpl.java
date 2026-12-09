package com.oacloud.screen.service.impl;

import com.oacloud.screen.service.ScreenService;
import com.oacloud.screen.support.ScreenCache;
import com.oacloud.screen.support.ScreenRange;
import com.oacloud.screen.support.ScreenScope;
import com.oacloud.screen.support.ScreenScopeResolver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 大屏聚合实现：按用户的数据范围分发到不同的加载器。
 *
 * <p><b>约定：所有指标一律在后端算好</b>（含中文名、百分比、时长），前端只做渲染。</p>
 *
 * <p>三套视图：</p>
 * <ul>
 *   <li>{@code ORG}（data_scope=ALL）：全公司运营版，另含「系统治理」屏。</li>
 *   <li>{@code DEPT}（data_scope=DEPT_TREE/DEPT）：本部门运营版，版式与 ORG 相同，
 *       指标口径全部收敛到本部门（含子部门）范围。</li>
 *   <li>{@code SELF}（data_scope=SELF）：个人工作台版，只看自己的流程、待办、考勤与 AI 用量。</li>
 * </ul>
 *
 * <p>缓存 key 必须带上「视图 + 用户」，否则不同范围的人会互相拿到对方的快照。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ScreenServiceImpl implements ScreenService {

    /** 数据范围解析器：按角色 data_scope 定出 ORG/DEPT/SELF 视图 */
    private final ScreenScopeResolver scopeResolver;
    /** 组织/部门版数据加载器 */
    private final ScreenOrgLoader orgLoader;
    /** 个人工作台版数据加载器 */
    private final ScreenPersonalLoader personalLoader;
    /** 系统治理屏加载器（仅 ORG + 管理员可见） */
    private final ScreenGovernanceLoader governanceLoader;
    /** 聚合结果缓存（key 含视图+用户+维度，防串数据） */
    private final ScreenCache cache;

    /** 前端不传 range 时的默认维度 */
    private static final ScreenRange DEFAULT_RANGE = ScreenRange.MONTH;

    // ==================== 视图配置 ====================

    @Override
    public Map<String, Object> profile(Long userId) {
        ScreenScope scope = scopeResolver.resolve(userId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("view", scope.view().name());
        result.put("dataScope", scope.dataScope());
        result.put("scopeLabel", scope.scopeLabel());
        result.put("title", switch (scope.view()) {
            case ORG -> "智慧 OA 数据大屏";
            case DEPT -> (scope.deptName().isEmpty() ? "本部门" : scope.deptName()) + "运营数据大屏";
            case SELF -> "我的工作数据大屏";
        });
        result.put("subtitle", switch (scope.view()) {
            case ORG -> "SMART OA DATA VISUALIZATION PLATFORM";
            case DEPT -> "DEPARTMENT OPERATION DASHBOARD";
            case SELF -> "MY WORKSPACE DASHBOARD";
        });

        Map<String, Object> user = new LinkedHashMap<>();
        user.put("userId", scope.userId());
        user.put("realName", scope.realName());
        user.put("deptName", scope.deptName());
        user.put("roleName", scope.roleName());
        user.put("roleCode", scope.roleCode());
        user.put("roleNames", scope.roleNames());
        result.put("user", user);
        result.put("tabs", tabs(scope));
        result.put("ranges", rangeOptions());
        result.put("defaultRange", DEFAULT_RANGE.key());
        return result;
    }

    /** 时间维度的可选项与默认值都由后端下发，前端不写死文案 */
    private List<Map<String, Object>> rangeOptions() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (ScreenRange range : ScreenRange.values()) list.add(range.toOption());
        return list;
    }

    /** 屏列表由后端下发，前端不自己拼「管理员 / 员工」分支 */
    private List<Map<String, Object>> tabs(ScreenScope scope) {
        return switch (scope.view()) {
            case ORG -> {
                List<Map<String, Object>> list = new ArrayList<>(List.of(
                        tab("overview", "运营总览"),
                        tab("approval", "审批专项"),
                        tab("attendance", "考勤专项"),
                        tab("ai", "AI 使用监控")));
                // 系统治理只给系统管理员；人事/财务/行政/公司领导同为全组织范围也看不到这一屏
                if (scope.canViewGovernance()) list.add(tab("governance", "系统治理"));
                yield list;
            }
            case DEPT -> List.of(
                    tab("overview", "运营总览"),
                    tab("approval", "审批专项"),
                    tab("attendance", "考勤专项"),
                    tab("ai", "AI 使用监控"));
            case SELF -> List.of(
                    tab("overview", "我的流程"),
                    tab("approval", "待我审批"),
                    tab("attendance", "我的考勤"),
                    tab("ai", "我的 AI 使用"));
        };
    }

    /** 构造单个屏 tab（key + 中文标签） */
    private Map<String, Object> tab(String key, String label) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("key", key);
        map.put("label", label);
        return map;
    }

    // ==================== 四个聚合屏 ====================

    @Override
    public Map<String, Object> overview(Long userId, ScreenRange range) {
        ScreenScope scope = scopeResolver.resolve(userId);
        return switch (scope.view()) {
            case ORG, DEPT -> cached(scope, "overview", range, () -> orgLoader.overview(scope, range));
            case SELF -> cached(scope, "overview", range, () -> personalLoader.overview(scope, range));
        };
    }

    @Override
    public Map<String, Object> approval(Long userId, ScreenRange range) {
        ScreenScope scope = scopeResolver.resolve(userId);
        return switch (scope.view()) {
            case ORG, DEPT -> cached(scope, "approval", range, () -> orgLoader.approval(scope, range));
            case SELF -> cached(scope, "approval", range, () -> personalLoader.approval(scope, range));
        };
    }

    @Override
    public Map<String, Object> attendance(Long userId, ScreenRange range) {
        ScreenScope scope = scopeResolver.resolve(userId);
        return switch (scope.view()) {
            case ORG, DEPT -> cached(scope, "attendance", range, () -> orgLoader.attendance(scope, range));
            case SELF -> cached(scope, "attendance", range, () -> personalLoader.attendance(scope, range));
        };
    }

    /** 屏 4 · AI 使用监控（组织/部门走组织加载器，个人走个人加载器） */
    @Override
    public Map<String, Object> ai(Long userId, ScreenRange range) {
        ScreenScope scope = scopeResolver.resolve(userId);
        return switch (scope.view()) {
            case ORG, DEPT -> cached(scope, "ai", range, () -> orgLoader.ai(scope, range));
            case SELF -> cached(scope, "ai", range, () -> personalLoader.ai(scope, range));
        };
    }

    // ==================== 屏 5 · 系统治理 ====================

    @Override
    public Map<String, Object> governance(Long userId, ScreenRange range) {
        ScreenScope scope = scopeResolver.resolve(userId);
        if (!scope.canViewGovernance()) {
            // 只有系统管理员能看平台治理数据；其余角色（含同为全组织范围的人事/财务/行政/公司领导）
            // 一律明确拒绝，而不是返回空壳
            Map<String, Object> denied = new LinkedHashMap<>();
            denied.put("allowed", false);
            denied.put("reason", "系统治理仅对系统管理员开放");
            return denied;
        }
        Map<String, Object> data = cached(scope, "governance", range, () -> governanceLoader.load(range));
        data.put("allowed", true);
        return data;
    }

    // ==================== 实时流水 ====================

    /** 实时流程流水（不缓存，滚动列表需要实时性） */
    @Override
    public List<Map<String, Object>> stream(Long userId, int limit) {
        ScreenScope scope = scopeResolver.resolve(userId);
        return switch (scope.view()) {
            case ORG, DEPT -> orgLoader.stream(scope, limit);
            case SELF -> personalLoader.stream(scope, limit);
        };
    }

    // ==================== 缓存 ====================

    /** 缓存 key 必须带上时间维度，否则切筛选后会拿回上一个维度的快照 */
    private <T> T cached(ScreenScope scope, String name, ScreenRange range, Supplier<T> loader) {
        return cache.get(scope.view().name() + ":" + scope.userId() + ":" + name + ":" + range.key(), loader);
    }
}
