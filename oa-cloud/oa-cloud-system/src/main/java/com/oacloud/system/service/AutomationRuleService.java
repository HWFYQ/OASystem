package com.oacloud.system.service;

import com.oacloud.common.result.PageResult;

import java.util.List;
import java.util.Map;

/**
 * 自动化规则：可视化 IFTTT「当 X 满足时执行 Y」。
 *
 * <p>把散落在 application.yml 里的阈值（如催办超时小时数）提到数据库，由管理员在界面配置。</p>
 */
public interface AutomationRuleService {

    /**
     * 分页查询规则。
     */
    PageResult<Map<String, Object>> page(Long userId, Long current, Long size,
                                         String keyword, String triggerType, Integer enabled);

    /**
     * 新增规则。
     */
    Map<String, Object> create(Long userId, Map<String, Object> params);

    /**
     * 修改规则（名称、触发/动作配置、启停）。
     */
    Map<String, Object> update(Long userId, Long ruleId, Map<String, Object> params);

    /**
     * 删除规则。
     */
    void delete(Long userId, Long ruleId);

    /**
     * 启停规则。
     */
    Map<String, Object> toggle(Long userId, Long ruleId, boolean enabled);

    /**
     * 立即执行一次规则（管理员点按钮，不受 enabled 约束）。
     */
    Map<String, Object> run(Long userId, Long ruleId);

    /**
     * 定时入口：执行所有启用中的规则。
     */
    Map<String, Object> runEnabledRules();

    /**
     * 规则执行日志。
     */
    List<Map<String, Object>> logs(Long userId, Long ruleId, Integer limit);

    /**
     * 触发类型 / 动作类型元数据，供前端下拉与参数表单渲染。
     */
    Map<String, Object> options();
}
