package com.oacloud.attendance.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.attendance.entity.PlanContent;
import com.oacloud.common.result.PageResult;

import java.util.List;
import java.util.Map;

/**
 * 工作计划服务接口
 * 主体：aoa_content content_type='plan'
 */
public interface PlanService {

    /**
     * 分页查询工作计划
     */
    PageResult<Map<String, Object>> getPlanPage(Page<PlanContent> page, Long userId, Long deptId,
                                                String title, String typeKey, String statusKey,
                                                String startDate, String endDate);

    /**
     * 获取某用户的全部工作计划
     */
    List<Map<String, Object>> getUserPlans(Long userId);

    /**
     * 根据ID获取工作计划详情
     */
    Map<String, Object> getPlanById(Long planId);

    /**
     * 新增工作计划
     */
    boolean addPlan(Map<String, Object> params);

    /**
     * 更新工作计划
     */
    boolean updatePlan(Map<String, Object> params);

    /**
     * 删除工作计划
     */
    boolean deletePlan(Long planId);

    /**
     * 追加工作计划的评论/评价（原系统 planComment 为累加追加语义）
     */
    boolean commentPlan(Long planId, String comment);
}
