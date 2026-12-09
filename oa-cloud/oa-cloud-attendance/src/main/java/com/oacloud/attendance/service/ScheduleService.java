package com.oacloud.attendance.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.attendance.entity.ScheduleContent;
import com.oacloud.common.result.PageResult;

import java.util.List;
import java.util.Map;

/**
 * 日程管理服务接口（精简表适配版）
 * 使用 aoa_content(content_type='schedule') + aoa_rel(SCHEDULE_USER)
 * 保持前端契约不变
 */
public interface ScheduleService {

    /**
     * 分页查询日程列表
     */
    PageResult<Map<String, Object>> getSchedulePage(Page<ScheduleContent> page, Long userId, Long deptId,
                                                    String title, String startDate, String endDate);

    /**
     * 获取用户的日程列表（日历月视图）
     */
    List<Map<String, Object>> getUserSchedules(Long userId);

    /**
     * 获取日程详情（含参与人）
     */
    Map<String, Object> getScheduleById(Long scheduleId);

    /**
     * 新增日程
     * @param schedule 日程信息（兼容旧 ScheduleList 字段）
     * @param userIds  参与人员ID列表
     * @return 是否成功
     */
    boolean addSchedule(Map<String, Object> schedule, List<Long> userIds);

    /**
     * 更新日程
     * @param schedule 日程信息
     * @param userIds  参与人员ID列表
     * @return 是否成功
     */
    boolean updateSchedule(Map<String, Object> schedule, List<Long> userIds);

    /**
     * 删除日程
     */
    boolean deleteSchedule(Long scheduleId);

    /**
     * 获取日程参与人员
     */
    List<Map<String, Object>> getScheduleUsers(Long scheduleId);
}
