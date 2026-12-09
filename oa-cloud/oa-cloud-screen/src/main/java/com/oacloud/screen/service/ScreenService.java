package com.oacloud.screen.service;

import com.oacloud.screen.support.ScreenRange;

import java.util.List;
import java.util.Map;

/**
 * 数据大屏聚合查询：全部在后端算好，前端只负责渲染。
 *
 * <p>每个聚合接口都接收 <code>userId</code>，由后端按角色数据范围决定「给什么数据」：
 * 组织运营版 / 部门运营版 / 个人工作台版。前端通过 {@link #profile} 拿到视图类型，
 * 不参与任何角色判断。</p>
 *
 * <p>时间维度同理：前端只回传后端下发的 key（{@code realtime/today/week/month/year}），
 * 窗口边界、趋势粒度、缺失数据补零全部由后端处理。</p>
 */
public interface ScreenService {

    /** 当前用户的大屏视图配置：视图类型、抬头、可见的屏列表、可选时间维度 */
    Map<String, Object> profile(Long userId);

    /** 屏 1 · 运营总览（组织/部门）／我的流程（个人） */
    Map<String, Object> overview(Long userId, ScreenRange range);

    /** 屏 2 · 审批专项（组织/部门）／待我审批（个人） */
    Map<String, Object> approval(Long userId, ScreenRange range);

    /** 屏 3 · 考勤专项（组织/部门）／我的考勤（个人） */
    Map<String, Object> attendance(Long userId, ScreenRange range);

    /** 屏 4 · AI 使用监控（组织/部门）／我的 AI 使用（个人） */
    Map<String, Object> ai(Long userId, ScreenRange range);

    /** 屏 5 · 系统治理（仅全组织数据范围） */
    Map<String, Object> governance(Long userId, ScreenRange range);

    /** 实时流程流水（大屏底部滚动列表） */
    List<Map<String, Object>> stream(Long userId, int limit);
}
