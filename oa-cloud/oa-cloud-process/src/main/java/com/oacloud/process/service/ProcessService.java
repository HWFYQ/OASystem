package com.oacloud.process.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.common.result.PageResult;
import com.oacloud.process.entity.Process;
import com.oacloud.process.entity.ProcessQuery;

import java.util.List;
import java.util.Map;

/**
 * 流程审批统一服务接口（精简表适配版）。
 *
 * <p>所有子类型表单 (holiday/bursement/evection/overtime/regular/resign/notepaper)
 * 均合并到 aoa_process：专属字段 -&gt; form_json，钱明细 -&gt; money_json，审批历史 -&gt; review_flow。
 * 保持原有 Controller 的所有路由与返回结构不变。</p>
 *
 * <p>实现类 {@code ProcessServiceImpl} 负责全部业务规则（谁能审、能否撤回、节点怎么推进），
 * Controller 只做参数接收。</p>
 */
public interface ProcessService {

    /* ==================== 核心流程接口 ==================== */

    /** 通用创建流程：params 里必须带 userId（申请人）、processType（类型）与表单字段，创建后自动启动首节点审批任务。 */
    Map<String, Object> createProcess(Map<String, Object> params);

    /** 提交考勤补卡并保存原始考勤快照。 */
    Map<String, Object> createAttendancePatch(Map<String, Object> params);

    /** 查询指定日期的考勤记录、作息规则与可补卡范围。 */
    Map<String, Object> getAttendancePatchContext(Long userId, String attendDate);

    /** 审批流程：params 里 result=1 通过、2 驳回（驳回必须带 opinion），审完由流程引擎推进到下一节点。 */
    void reviewProcess(Long processId, Map<String, Object> params);

    /** 我发起的流程（发起人 = 当前用户），分页 + 条件筛选。 */
    PageResult<Map<String, Object>> getMyStartedProcesses(Page<Process> page, Long userId, ProcessQuery query);

    /** 我待审批的流程（当前节点待审人是当前用户，任务状态 PENDING）。 */
    PageResult<Map<String, Object>> getMyTodoProcesses(Page<Process> page, Long userId, ProcessQuery query);

    /** 我已审批的流程（review_flow 中包含当前用户） */
    PageResult<Map<String, Object>> getMyApprovedProcesses(Page<Process> page, Long userId, ProcessQuery query);

    /** 流程统计：我发起的 / 待我审批 / 我已办 / 抄送我的，附带近 7 天迷你图序列 */
    Map<String, Object> getProcessStatistics(Long userId);

    /** 流程类型下拉项：{value, label, tag, icon}，由后端维护，前端不硬编码 */
    List<Map<String, Object>> getProcessTypes();

    /**
     * 字典项：process_status / process_type 等，读 aoa_dict，
     * 返回 [{id, name, color}]，前端下拉直接用，不硬编码选项。
     */
    List<Map<String, Object>> getDict(String model);

    /** 撤回流程：仅发起人可撤，且流程尚未终结；是否允许由后端判定 */
    void recallProcess(Long processId, Long userId);

    /* ===== 可配置审批引擎：扩展审批动作 ===== */

    /** 转办：当前审批人把自己的任务交给他人，对方审完直接进入下一节点 */
    void transferProcess(Long processId, Long fromUserId, Long toUserId, String remark);

    /** 加签：当前审批人临时增加本节点的审批人 */
    void addSignProcess(Long processId, Long operatorId, List<Long> userIds, String remark);

    /** 催办：发起人催促当前审批人处理 */
    void urgeProcess(Long processId, Long fromUserId, String content);

    /** 终止：管理员在任意节点终止流程 */
    void terminateProcess(Long processId, Long operatorId, String reason);

    /** 查询某流程的审批链预览（节点顺序、审批人、状态） */
    List<Map<String, Object>> getProcessFlow(Long processId);

    /** 扫描出已超时且仍待审的任务ID（定时任务入口） */
    List<Long> findTimeoutTaskIds();

    /**
     * 处理单条超时任务：按节点配置的 timeout_action 自动通过 / 自动驳回 / 转上级。
     * 单条独立事务，失败不影响其余任务。返回是否实际执行了动作。
     */
    boolean handleTimeoutTask(Long taskId);

    /** 流程详情：含 form_json 解析后的对应表单 + review_flow 解析后的审批记录 */
    Map<String, Object> getProcessDetail(Long processId, Long viewerId);

    /**
     * 流程表单（带当前节点字段级权限 read/edit/hide）。
     * 仅当前待审人能拿到 edit，其余人一律降级为 read；hide 字段不返回。
     */
    Map<String, Object> getProcessForm(Long processId, Long operatorId);

    /** 断言当前用户有查看该流程的权限（发起人/审批人/抄送人/管理员），不满足直接抛业务异常 */
    void assertCanView(Long processId, Long requesterId);

    /** 断言当前用户有编辑该流程的权限（通常是发起人且流程未终结），不满足直接抛业务异常 */
    void assertCanEdit(Long processId, Long requesterId);

    /** 流程列表搜索：按名称/类型/状态筛选，只返回列表（不分页），可见范围由 processUserId 决定 */
    List<Map<String, Object>> searchProcesses(String processName, String processType,
                                              Integer processStatus, Long processUserId);

    /* ==================== 请假 ==================== */

    /** 提交请假申请：校验起止时间与重复请假后落库，返回流程ID */
    Long submitHoliday(Map<String, Object> holidayParams);

    /** 请假详情：返回 form_json 解析出的请假字段 */
    Map<String, Object> getHolidayDetail(Long holidayId);

    /** 修改请假单（仅发起人、流程未终结）：返回是否更新成功 */
    boolean updateHolidayById(Map<String, Object> params);

    /* ==================== 报销 ==================== */

    /** 提交报销申请：主表字段 + details 明细数组，金额汇总写入 total_money */
    Long submitBursement(Map<String, Object> bursementParams, List<Map<String, Object>> details);

    /** 报销详情：主表字段 + 明细数组 */
    Map<String, Object> getBursementDetail(Long bursementId);

    /* ==================== 出差 ==================== */

    /** 提交出差申请：evectionParams 是行程主表，moneyParams 是交通/住宿等费用 */
    Long submitEvection(Map<String, Object> evectionParams, Map<String, Object> moneyParams);

    /** 出差详情：行程主表 + 费用信息 */
    Map<String, Object> getEvectionDetail(Long evectionId);

    /* ==================== 加班 ==================== */

    /** 提交加班申请：加班日期、时段、事由 */
    Long submitOvertime(Map<String, Object> overtimeParams);

    /** 加班详情 */
    Map<String, Object> getOvertimeDetail(Long overtimeId);

    /** 修改加班单（仅发起人、流程未终结） */
    boolean updateOvertimeById(Map<String, Object> params);

    /* ==================== 转正 ==================== */

    /** 提交转正申请：入职日期、转正说明等 */
    Long submitRegular(Map<String, Object> regularParams);

    /** 转正详情 */
    Map<String, Object> getRegularDetail(Long regularId);

    /** 修改转正单（仅发起人、流程未终结） */
    boolean updateRegularById(Map<String, Object> params);

    /* ==================== 离职 ==================== */

    /** 提交离职申请：离职原因、预计离职日期 */
    Long submitResign(Map<String, Object> resignParams);

    /** 离职详情 */
    Map<String, Object> getResignDetail(Long resignId);

    /** 修改离职单（仅发起人、流程未终结） */
    boolean updateResignById(Map<String, Object> params);

    /* ==================== 便签 ==================== */

    /** 创建便签：creater 存的是字符串形式的用户ID */
    boolean createNotepaper(Map<String, Object> notepaperParams);

    /** 某人创建的全部便签（按 creater 字符串过滤） */
    List<Map<String, Object>> getNotepapersByCreater(String creater);

    /** 修改便签（只能改自己的） */
    boolean updateNotepaper(Map<String, Object> notepaperParams);

    /** 删除便签（只能删自己的） */
    boolean deleteNotepaper(Long notepaperId);
}
