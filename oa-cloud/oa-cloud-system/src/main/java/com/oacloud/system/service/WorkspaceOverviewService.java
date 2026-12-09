package com.oacloud.system.service;

import java.util.Map;

/**
 * 首页工作台概览：四张统计卡片所需的数值与迷你图数据。
 *
 * <p>为什么放在后端算：首页卡片上的迷你图（在岗占比、本月打卡日历、待办完成率、
 * 通知到达趋势）都需要各自的聚合口径，如果交给前端，就得让前端同时调用考勤、流程、
 * 通知三个模块的接口再自行拼装统计口径。这里统一在后端聚合，前端只负责按字段渲染。</p>
 */
public interface WorkspaceOverviewService {

    /**
     * 聚合当前登录人首页概览。
     *
     * @param userId 当前登录人；个人口径（打卡、待办、通知）都以它为准
     * @return onDuty / attend / todo / notice 四组数据
     */
    Map<String, Object> overview(Long userId);
}
