package com.oacloud.notice.service;

import com.baomidou.mybatisplus.core.metadata.IPage;

import java.util.List;
import java.util.Map;

/**
 * 通知统一服务接口
 * 主表：aoa_content content_type='notice'
 * 已读：aoa_rel rel_type='NOTICE_USER'  read_flag=1
 */
public interface NoticeService {

    /** 分页组合查询：标题、类型、状态、发布时间和发布人可任意叠加 */
    IPage<Map<String, Object>> getNoticePage(Long current, Long size, String title, Long typeId,
                                              Long statusId, String startDate, String endDate, Long userId);

    /** 详情 */
    NoticeContentResult getNoticeById(Long id);

    /** 发布通知 + 记录已读关联(所有目标用户默认未读) */
    boolean publishNotice(Map<String, Object> noticeParams, List<Long> targetUserIds);

    /** 更新通知（仅发布人可改，requesterId 用于归属校验） */
    boolean updateNotice(Map<String, Object> noticeParams, Long requesterId);

    /** 删除通知（仅发布人可删，逻辑删除） */
    boolean removeNotice(Long id, Long requesterId);

    /** 当前用户的通知列表(含未读标记) */
    List<Map<String, Object>> getNoticeListForUser(Long userId, Long type);

    /** 看详情同时 mark read：存在则 update read_flag=1, 不存在则 insert */
    boolean markAsRead(Long noticeId, Long userId);

    /** 全部标记已读 */
    boolean markAllAsRead(Long userId);

    /** 未读数统计 */
    long getUnreadCount(Long userId);

    /** 简易详情结构（内部返回值载体） */
    class NoticeContentResult {
        /** 通知ID */
        public Long noticeId;
        /** 标题 */
        public String noticeTitle;
        /** 正文 */
        public String noticeContent;
        /** 发布时间 */
        public Object noticeTime;
        /** 状态ID */
        public Long statusId;
        /** 类型ID */
        public Long typeId;
        /** 发布人ID */
        public Long userId;
        /** 是否紧急 */
        public Boolean noticeUrgent;
    }
}
