package com.oacloud.discuss.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 通用关系 aoa_rel:
 *  LOVE_DISCUSS: source=discuss_content_id target=userId
 *  LOVE_REPLY:   source=reply_content_id target=userId extra.source_type='reply'
 *  VOTE_USER:    source=poll_title_content_id target=userId extra.option=选项值(或 optionId)
 */
@Data
@TableName(value = "aoa_rel", autoResultMap = true)
public class Rel implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 关系记录主键，数据库自增 */
    @TableId(value = "rel_id", type = IdType.AUTO)
    private Long relId;

    /** 关系类型：LOVE_DISCUSS 点赞帖子 / LOVE_REPLY 点赞回复 / VOTE_USER 投票 */
    private String relType;

    /** 来源ID = 内容ID（帖子/回复/投票标题） */
    private Long sourceId;

    /** 目标ID = 用户ID（点赞人/投票人） */
    private Long targetId;

    /** 是否已读 */
    private Integer readFlag;

    /** 是否标星 */
    private Integer starFlag;

    /** 是否移入回收站 */
    private Integer trashFlag;

    /** 状态键（点赞/投票场景不使用，保留通用结构） */
    private String statusKey;

    /** 排序值 */
    private Integer sortValue;

    /** VOTE_USER: {option: 选项optionId} ; LOVE_REPLY: {source_type: 'reply'} */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> extra;

    private LocalDateTime createTime;
}
