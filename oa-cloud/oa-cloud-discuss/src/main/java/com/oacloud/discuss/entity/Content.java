package com.oacloud.discuss.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 通用内容实体：讨论/回复/评论/投票标题 都用 aoa_content
 *  - content_type = 'DISCUSS' → 帖子
 *  - content_type = 'REPLY'   → 回复 extra.parentId=discussId, extra.replyUser=被回复人Id
 *  - content_type = 'COMMENT' → 评论 extra.parentId=replyId
 *  - content_type = 'POLL_TITLE' → 投票 extra={discussionId, options:[{optionId,name,voteCount}], onevote}
 */
@Data
@TableName(value = "aoa_content", autoResultMap = true)
public class Content implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 内容主键，数据库自增 */
    @TableId(value = "content_id", type = IdType.AUTO)
    private Long contentId;

    /** 内容类型：DISCUSS 帖子 / REPLY 回复 / COMMENT 评论 / POLL_TITLE 投票标题 */
    private String contentType;

    /** DISCUS 标题 / REPLY&COMMENT 通常空 / POLL_TITLE=投票标题 */
    private String title;

    /** DISCUSS 正文 / REPLY 内容 / COMMENT 内容 */
    private String content;

    /** 作者用户ID */
    private Long userId;

    private Long deptId;

    private String statusKey;

    /** DISCUSS: 分类 typeId */
    private String typeKey;

    /** DISCUSS: 置顶 1/0 */
    private Integer top;

    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<Long> attachIds;

    /** DISCUSS: {view_count} ; REPLY: {parentId, replyUser} ; COMMENT: {parentId} ; POLL_TITLE: {discussionId, options:[{optionId,name,voteCount}], onevote} */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> extra;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    private Integer isDeleted;
}
