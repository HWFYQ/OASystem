package com.oacloud.notice.service;

import com.baomidou.mybatisplus.core.metadata.IPage;

import java.util.List;
import java.util.Map;

/**
 * 公告展示层服务：列表/详情所需的一切字段（类型名称、状态名称、颜色、发布人、
 * 已读状态、通知范围、附件）全部在后端组装，前端只负责渲染。
 */
public interface NoticeViewService {

    /**
     * 公告分页列表
     *
     * @param userId     当前查看者（用于已读标记）
     * @param canPublish 是否具备 notice:publish 权限（无权限只能看到"已发布"公告）
     * @param plainTimeSort true 时忽略置顶，纯按发布时间倒序（小铃铛等"最新动态"场景）
     */
    IPage<Map<String, Object>> listNotices(Long current, Long size, Long userId, String title,
                                           Long typeId, Long statusId, String startDate, String endDate,
                                           boolean canPublish, boolean plainTimeSort);

    /** 公告详情（含正文、范围、附件、已读状态） */
    Map<String, Object> getDetail(Long id, Long userId);

    /** 字典项：notice_type / notice_status，返回 { key, value, color, tagType } */
    List<Map<String, Object>> getDict(String model);
}
