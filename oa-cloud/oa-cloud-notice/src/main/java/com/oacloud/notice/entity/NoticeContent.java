package com.oacloud.notice.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.SqlCondition;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 通知公告实体 - 复用精简表 aoa_content，content_type='notice'
 *
 * 对应新表字段映射：
 *  - content_id   = noticeId  (主键)
 *  - content_type = 'notice'  (固定，必须带此条件查询)
 *  - title        = noticeTitle
 *  - content      = noticeContent
 *  - user_id      = 发布人 userId
 *  - dept_id      = deptId
 *  - status_key   = statusId (字典 notice_status)
 *  - type_key     = typeId (字典 notice_type)
 *  - top          = 是否置顶 TINYINT
 *  - attach_ids   = 附件 JSON 数组
 *  - extra JSON   = {noticeUrgent, noticeTime} (旧剩余字段)
 *  - create_time  = 发布时间
 *  - is_deleted   = 逻辑删除
 */
// @Data：Lombok 自动生成 getter/setter 等；@TableName：复用精简内容表 aoa_content
@Data
@TableName("aoa_content")
public class NoticeContent implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 内容类型常量：公告固定为 'notice'（查询时必须带上此条件） */
    public static final String NOTICE = "notice";

    /** 内容主键（= 通知ID），数据库自增 */
    @TableId(value = "content_id", type = IdType.AUTO)
    private Long contentId;

    /** 内容类型：固定为 'notice' */
    // @TableField(condition = SqlCondition.EQUAL)：实体查询时自动拼 content_type = ? 条件，防误查其它内容
    @TableField(condition = SqlCondition.EQUAL)
    private String contentType = NOTICE;

    /** 标题 */
    private String title;

    /** 通知内容 */
    private String content;

    /** 发布人用户ID */
    private Long userId;

    /** 部门ID */
    private Long deptId;

    /** 状态key - 字典 dict_model='notice_status' */
    private Integer statusKey;

    /** 类型key - 字典 dict_model='notice_type' */
    private Integer typeKey;

    /** 是否置顶 (TINYINT) */
    private Integer top;

    /** 附件ID数组 JSON */
    private String attachIds;

    /** 扩展 JSON：{noticeUrgent, ...} */
    private String extra;

    /** 发布时间，JSON 输出为格式化字符串 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime createTime;

    /** 更新时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime updateTime;

    /** 逻辑删除标记：0 正常 / 1 已删除 */
    private Integer isDeleted;

    /* ============ 兼容旧字段别名 ============ */

    public Long getNoticeId() { return this.contentId; }
    public void setNoticeId(Long noticeId) { this.contentId = noticeId; }

    public String getNoticeTitle() { return this.title; }
    public void setNoticeTitle(String noticeTitle) { this.title = noticeTitle; }

    public String getNoticeContent() { return this.content; }
    public void setNoticeContent(String noticeContent) { this.content = noticeContent; }

    public Long getStatusId() { return this.statusKey != null ? this.statusKey.longValue() : null; }
    public void setStatusId(Long statusId) { this.statusKey = statusId != null ? statusId.intValue() : null; }

    public Long getTypeId() { return this.typeKey != null ? this.typeKey.longValue() : null; }
    public void setTypeId(Long typeId) { this.typeKey = typeId != null ? typeId.intValue() : null; }
}
