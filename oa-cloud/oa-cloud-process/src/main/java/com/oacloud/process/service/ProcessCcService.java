package com.oacloud.process.service;

import java.util.List;
import java.util.Map;

/**
 * 流程抄送服务
 *
 * 之前抄送只存在 form_json.ccUsers 里（JSON 数组），无法做已读标记、分页与统计。
 * 这里把抄送落到 aoa_process_cc 表：发起时写入，节点推进到抄送节点时补写。
 */
// 接口只声明能力，落库与校验都在 ProcessCcServiceImpl。
// 抄送与审批的区别：抄送人不占审批岗位、不影响流转，只读；因此本接口没有"审批"类方法。
public interface ProcessCcService {

    /** 抄送我的（分页，可按已读状态、流程状态、流程名称筛选） */
    // 参数：userId 被抄送人（当前登录人，必传）；
    //       isRead 0 未读 / 1 已读，其它值或不传视为不过滤；
    //       statusKey 流程状态过滤（1~5），null 不过滤；
    //       processName 流程名称关键字（模糊），null 不过滤；
    //       current 第几页（<=0 按第 1 页）、size 每页条数（<=0 按 10，最大 100）。
    // 返回：{list:[抄送卡片], total, current, size, unread}；
    //       抄送卡片已把流程名称/类型/申请人/状态拼好，前端不用再逐条查流程。
    Map<String, Object> listMine(Long userId, Integer isRead, Integer statusKey,
                                 String processName, long current, long size);

    /** 抄送我的未读数量 */
    // 入参当前登录人；返回 aoa_process_cc 中 user_id = 我 且 is_read = 0 的条数（顶栏红点用）
    long countUnread(Long userId);

    /** 标记已读 */
    // ccId 是抄送记录ID（不是流程ID）；userId 用来校验"只能标记自己的抄送"，为 null 时跳过校验。
    // 无返回值：已经是已读的直接返回，不重复写库。
    void markRead(Long ccId, Long userId);

    /** 一键全部已读 */
    // 把该用户所有未读抄送批量置为已读，返回本次实际更新的条数（0 表示本来就没有未读）
    int markAllRead(Long userId);

    /** 补抄送（流程在途时由发起人/审批人追加） */
    // 参数：processId 目标流程；userIds 待追加的人（内部去重、去掉发起人自己、过滤停用账号）；
    //       nodeCode 从哪个节点起抄送，null 表示全程抄送；operatorId 操作人。
    // 返回真正新增的条数：已在抄送名单里的会跳过，所以可能小于 userIds.size()。
    int addCc(Long processId, List<Long> userIds, String nodeCode, Long operatorId);

    /**
     * 历史数据补齐：把 form_json.ccUsers 同步进 aoa_process_cc。
     * 只处理还没落表的部分，重复调用无副作用。
     */
    // 入参流程ID，返回本次补写了几条；流程不存在或 form_json 里没有 ccUsers 时返回 0。
    // 补写记录的 create_time 用流程申请时间，避免历史数据全挤在补数据那一刻、排序错乱。
    int backfillFromFormJson(Long processId);
}
