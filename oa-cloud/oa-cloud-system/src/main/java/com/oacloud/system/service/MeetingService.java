package com.oacloud.system.service;

import com.oacloud.common.result.PageResult;

import java.util.List;
import java.util.Map;

/**
 * 会议助手服务：会议室预定、冲突检测、AI 生成会议纪要。
 */
public interface MeetingService {

    /**
     * 创建会议预定（自动检测冲突）。
     */
    Map<String, Object> createMeeting(Long requesterId, Map<String, Object> params);

    /**
     * 更新会议预定（自动检测冲突）。
     */
    Map<String, Object> updateMeeting(Long requesterId, Long meetingId, Map<String, Object> params);

    /**
     * 取消会议。
     */
    void cancelMeeting(Long requesterId, Long meetingId);

    /**
     * 分页查询会议列表。
     */
    PageResult<Map<String, Object>> page(Long requesterId, Long current, Long size,
                                          Long roomId, String status, String keyword,
                                          String startDate, String endDate, String meetingMode);

    /**
     * 查询某会议室在指定时间段内的冲突会议。
     */
    List<Map<String, Object>> findConflicts(Long roomId, String startTime, String endTime, Long excludeMeetingId);

    /**
     * 根据会议 ID 获取详情。
     */
    Map<String, Object> detail(Long requesterId, Long meetingId);

    /**
     * 调用 AI 生成会议纪要并解析出待办项。
     */
    Map<String, Object> generateMinutes(Long requesterId, Long meetingId, String rawText);

    /**
     * 某一天的会议室时间轴：全部会议室 + 当天全部未取消会议（供会议管理总览画甘特图）。
     */
    Map<String, Object> timeline(String date, Long requesterId);

    /**
     * 某一天同会议室互相重叠的会议对（预定冲突台账）。
     */
    List<Map<String, Object>> conflictPairs(String date, Long requesterId);

    /**
     * 管理员治理：全部线上会议台账（只读，不参与开会/派任务等业务操作）。
     */
    PageResult<Map<String, Object>> adminLivePage(Long requesterId, Long current, Long size,
                                                   String keyword, String status);

    /**
     * 管理员治理：强制结束某场会议——把结束时间提前到当前时刻，各端「到点自动关会」逻辑随即生效。
     */
    void endMeetingNow(Long requesterId, Long meetingId);

    /**
     * 正在进行 + 未来一天内即将开始的会议。
     */
    List<Map<String, Object>> upcoming(Long requesterId);

    /**
     * 我受邀参加的线上会议（含会议号，供「线上参会」页直接加入）。
     */
    List<Map<String, Object>> myInvites(Long userId);

    /**
     * 按会议号解析线上会议（加入会议时用），返回主持人、起止时间及请求者是否为主持人。
     * 兼容旧格式 M{会议ID}。
     */
    Map<String, Object> resolveByNo(String meetingNo, Long requesterId);

    /**
     * 我尚未读过的线上会议邀请数（侧栏「线上参会」红色徽标）。
     */
    int inviteUnreadCount(Long userId);

    /**
     * 我当前仍未结束的线上会议数（主持或受邀都算），供「会议管理」父菜单与
     * 「线上会议」页签显示角标；会议结束或被取消后实时归零，与是否读过邀请无关。
     */
    int activeLiveCount(Long userId);

    /**
     * 标记某场会议的邀请为已读（进入线上参会页即调用，徽标随之消失）。
     */
    void readInvite(Long userId, Long meetingId);
}
