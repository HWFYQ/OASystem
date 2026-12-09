package com.oacloud.discuss.service;

import java.util.List;
import java.util.Map;

/**
 * 回复/评论业务接口（回复与评论都存 aoa_content，靠 content_type 区分）
 */
public interface ReplyService {

    /** 某讨论的回复列表（树形组装评论与点赞信息，currentUserId 用于计算"我是否点过赞"） */
    List<Map<String, Object>> getReplyByDiscussId(Long discussId, Long currentUserId);

    /** 新增回复（replyUser 为被回复人，可空） */
    boolean addReply(Long discussId, Long userId, String content, Long replyUser);

    /** 删除回复（级联删除其下的评论与点赞） */
    boolean deleteReply(Long replyId);

    /** 新增评论（挂在某条回复下） */
    boolean addComment(Long replyId, Long commentUserId, String comment);

    /** 删除评论 */
    boolean deleteComment(Long commentId);

    /** 点赞/取消点赞回复（幂等切换） */
    Map<String, Object> loveReply(Long replyId, Long userId);

    /** 回复点赞数 */
    Integer getReplyLoveCount(Long replyId);
}
