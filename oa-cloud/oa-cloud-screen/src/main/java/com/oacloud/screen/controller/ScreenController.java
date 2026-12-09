package com.oacloud.screen.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.screen.service.ScreenService;
import com.oacloud.screen.support.ScreenRange;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 数据大屏接口。
 *
 * <p>约定：<code>/api/screen/**</code> → 网关重写为 <code>/screen/api/screen/**</code>，
 * 与本服务 <code>context-path=/screen</code> + 这里的 <code>@RequestMapping("/api/screen")</code> 对齐。</p>
 *
 * <p>三套视图由后端按 <code>aoa_role_.data_scope</code> 裁定，前端只消费 {@code /profile}
 * 下发的视图类型与屏列表：</p>
 * <ul>
 *   <li>{@code ORG}：全公司运营版（另含系统治理屏）</li>
 *   <li>{@code DEPT}：本部门运营版</li>
 *   <li>{@code SELF}：个人工作台版</li>
 * </ul>
 *
 * <p>四个聚合接口各返回一屏数据，避免前端多次请求、也避免前端自己算指标。</p>
 */
// @RestController：返回 JSON；@RequestMapping：统一路径前缀（与网关路由 /api/screen 对齐）
@RestController
@RequestMapping("/api/screen")
// @RequiredArgsConstructor：为 final 字段生成构造器注入
@RequiredArgsConstructor
public class ScreenController {

    /** 大屏查看权限点（在 aoa_permission / aoa_role_permission 里配置） */
    public static final String PERMISSION = "screen:view";

    /** 大屏指标聚合服务（所有指标后端算好，前端只渲染） */
    private final ScreenService screenService;

    /** 权限守卫：每个接口入口统一校验 screen:view 权限 */
    private final PermissionGuard permissionGuard;

    /**
     * 大屏视图配置：视图类型、抬头文案、当前用户、可见屏列表、可选时间维度。
     *
     * <p>前端进入大屏前先调这个接口，之后按 {@code view} 渲染对应版式、按 {@code ranges}
     * 渲染时间筛选器，不自己判断角色、也不写死时间选项。</p>
     */
    @GetMapping("/profile")
    public R<Map<String, Object>> profile(@RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, PERMISSION);
        return R.ok(screenService.profile(userId));
    }

    /** 屏 1 · 运营总览（组织/部门）／我的流程（个人） */
    @GetMapping("/overview")
    public R<Map<String, Object>> overview(@RequestParam(name = "range", required = false) String range,
                                           @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, PERMISSION);
        return R.ok(screenService.overview(userId, ScreenRange.parse(range)));
    }

    /** 屏 2 · 审批专项（组织/部门）／待我审批（个人） */
    @GetMapping("/approval")
    public R<Map<String, Object>> approval(@RequestParam(name = "range", required = false) String range,
                                           @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, PERMISSION);
        return R.ok(screenService.approval(userId, ScreenRange.parse(range)));
    }

    /** 屏 3 · 考勤专项（组织/部门）／我的考勤（个人） */
    @GetMapping("/attendance")
    public R<Map<String, Object>> attendance(@RequestParam(name = "range", required = false) String range,
                                             @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, PERMISSION);
        return R.ok(screenService.attendance(userId, ScreenRange.parse(range)));
    }

    /** 屏 4 · AI 使用监控（组织/部门）／我的 AI 使用（个人） */
    @GetMapping("/ai")
    public R<Map<String, Object>> ai(@RequestParam(name = "range", required = false) String range,
                                     @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, PERMISSION);
        return R.ok(screenService.ai(userId, ScreenRange.parse(range)));
    }

    /** 屏 5 · 系统治理：账号 / 角色 / 部门编制 / 系统操作量（仅全公司范围） */
    @GetMapping("/governance")
    public R<Map<String, Object>> governance(@RequestParam(name = "range", required = false) String range,
                                             @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, PERMISSION);
        return R.ok(screenService.governance(userId, ScreenRange.parse(range)));
    }

    /**
     * 实时流程流水（大屏底部滚动列表）。
     *
     * <p>个人视角下只返回「与我相关」的流程：我发起的或待我审批的。</p>
     *
     * <p>为什么是轮询而不是 SSE：原生 <code>EventSource</code> 不能携带自定义请求头，
     * 而本项目靠 <code>X-User-Id</code> 传递身份；前端用 axios 定时拉取即可，改动最小也最可靠。</p>
     */
    @GetMapping("/stream")
    public R<List<Map<String, Object>>> stream(@RequestParam(name = "limit", required = false) Integer limit,
                                               @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, PERMISSION);
        return R.ok(screenService.stream(userId, limit == null ? 20 : limit));
    }
}
