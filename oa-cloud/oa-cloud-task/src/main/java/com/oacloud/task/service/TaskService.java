package com.oacloud.task.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.oacloud.task.entity.Task;

import java.util.List;
import java.util.Map;

/**
 * 任务统一服务接口（精简表适配版）
 * 合并原 TasklistService / TaskloggerService / TaskuserService
 * 主表 aoa_task；接收人 aoa_rel(TASK_USER)；日志/评论 放 extra JSON
 */
public interface TaskService {

    /* ============ 任务 CRUD / 分页 ============ */
    IPage<Map<String, Object>> getTaskPage(Long current, Long size, String title, Long userId, Integer statusId, Integer typeId);

    Task getById(Long id);

    Map<String, Object> getDetail(Long id);

    void assertCanView(Long taskId, Long requesterId);

    void assertCanManage(Long taskId, Long requesterId);

    boolean addTask(Task task, List<Long> receiverIds);

    boolean updateTask(Task task, List<Long> receiverIds);

    boolean removeById(Long id);

    /* ============ 我发布 / 我接收 ============ */
    List<Map<String, Object>> getMyPublishedTasks(Long userId);

    /**
     * 我接收的任务
     * @param tab 分组：progress（进行中）/ done（已完成）/ overdue（已逾期），为空返回全部
     *            分组规则由后端判定（含是否逾期），前端只传页签
     */
    List<Map<String, Object>> getMyReceivedTasks(Long userId, String tab);

    /** 我接收任务的各页签数量：{progress, done, overdue} */
    Map<String, Object> getMyReceivedTabCounts(Long userId);

    /** 字典项（task_status / task_type）：{id, name, color} */
    List<Map<String, Object>> getDict(String model);

    /* ============ 任务看板 ============ */

    /** 看板左侧任务树：我的任务视图（全部/我发布的/我接收的/已逾期）+ 按类型分组，计数由后端统计 */
    List<Map<String, Object>> getBoardTree(Long userId);

    /**
     * 看板数据：按状态字典分列的卡片。
     *
     * @param view   all（全部）/ published（我发布的）/ received（我接收的）/ overdue（已逾期）
     * @param typeId 任务类型字典ID，可选
     */
    Map<String, Object> getBoard(Long userId, String view, Integer typeId);

    /* ============ 状态 ============ */
    boolean updateTaskStatus(Long id, Integer statusId, Long userId);

    /** 更新接收人个人状态 */
    boolean updateUserTaskStatus(Long taskId, Long userId, Integer statusId);

    /* ============ 评论 / 日志 ============ */

    /**
     * 添加处理日志。
     *
     * @param attachIds 本次日志上传的附件ID列表，会同步汇总到任务主表 attach_ids
     * @param progress  本次日志对应的完成进度(0-100)，会同步写入 extra.progress 作为任务节点进度
     */
    boolean addComment(Long taskId, Long userId, String loggerTitle, String taskDescribe,
                       Integer statusId, List<Long> attachIds, Integer progress);

    List<Map<String, Object>> getTaskLoggers(Long taskId);
}
