package com.oacloud.notice.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 通知-用户关联（通用关系 aoa_rel）
 * rel_type='NOTICE_USER'  source_id=content_id(notice)  target_id=user_id  read_flag=1 已读
 */
// @Data：Lombok 自动生成 getter/setter 等；@TableName：映射通用关系表 aoa_rel
@Data
@TableName("aoa_rel")
public class NoticeRel implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 关系类型常量：公告-用户 */
    public static final String TYPE_NOTICE_USER = "NOTICE_USER";

    /** 关系记录主键，数据库自增 */
    @TableId(value = "rel_id", type = IdType.AUTO)
    private Long relId;

    /** 关系类型（本表只存 NOTICE_USER） */
    private String relType;

    /** 通知ID = aoa_content.content_id */
    private Long sourceId;

    /** 用户ID */
    private Long targetId;

    /** 已读标记 0=未读 1=已读 */
    private Integer readFlag;

    /** 是否标星 */
    private Integer starFlag;

    /** 是否移入回收站 */
    private Integer trashFlag;

    /** 状态键（公告场景不使用，保留通用结构） */
    private Integer statusKey;

    /** 排序值 */
    private Integer sortValue;

    /** 扩展 JSON 字段 */
    private String extra;

    /** 创建时间（= 收到通知的时间） */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime createTime;

    /* ============ 兼容旧字段 ============ */

    public Long getRelationId() { return this.relId; }
    public void setRelationId(Long relationId) { this.relId = relationId; }

    public Long getNoticeId() { return this.sourceId; }
    public void setNoticeId(Long noticeId) { this.sourceId = noticeId; }

    public Boolean getRead() { return this.readFlag != null && this.readFlag == 1; }
    public void setRead(Boolean read) { this.readFlag = Boolean.TRUE.equals(read) ? 1 : 0; }
}
