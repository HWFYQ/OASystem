package com.oacloud.attendance.entity;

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
 * 工作计划实体 - 复用精简表 aoa_content (content_type='plan')
 * <p>
 * 原 OASystem 使用独立表 aoa_plan_list，新精简库已移除该表，
 * 这里按与 {@link ScheduleContent} 一致的约定落到通用内容表：
 * <ul>
 *   <li>标题       -> title</li>
 *   <li>计划内容   -> content</li>
 *   <li>开始/结束  -> start_time / end_time（aoa_content 原生列）</li>
 *   <li>类型/状态  -> type_key / status_key（aoa_dict: plan_type / plan_status）</li>
 *   <li>标签、计划总结、计划评论 -> extra JSON</li>
 * </ul>
 */
@Data
@TableName("aoa_content")
public class PlanContent implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 内容类型常量：工作计划 */
    public static final String CONTENT_TYPE = "plan";

    /** 主键ID */
    @TableId(value = "content_id", type = IdType.AUTO)
    private Long contentId;

    /** 内容类型 = plan */
    @TableField(condition = SqlCondition.EQUAL)
    private String contentType = CONTENT_TYPE;

    /** 计划标题 */
    private String title;

    /** 计划内容 (plan_content) */
    private String content;

    /** 创建人ID (plan_user_id) */
    private Long userId;

    /** 部门ID */
    private Long deptId;

    /** 状态key -> aoa_dict.plan_status */
    private String statusKey;

    /** 类型key -> aoa_dict.plan_type */
    private String typeKey;

    /** 是否置顶 (TINYINT) */
    private Integer top;

    /** 附件ID数组 JSON */
    private String attachIds;

    /** 扩展字段 JSON：{label, planSummary, planComment} */
    private String extra;

    /** 计划开始时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime startTime;

    /** 计划结束时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime endTime;

    /** 创建时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime createTime;

    /** 更新时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime updateTime;

    /** 逻辑删除 */
    private Integer isDeleted;

    /* ========== 兼容旧 aoa_plan_list 字段别名 ========== */

    /** planId -> contentId */
    public Long getPlanId() {
        return this.contentId;
    }
    public void setPlanId(Long planId) {
        this.contentId = planId;
    }

    /** statusId -> statusKey */
    public Long getStatusId() {
        if (this.statusKey == null) return null;
        try {
            return Long.valueOf(this.statusKey);
        } catch (NumberFormatException e) {
            return null;
        }
    }
    public void setStatusId(Long statusId) {
        this.statusKey = statusId != null ? String.valueOf(statusId) : null;
    }

    /** typeId -> typeKey */
    public Long getTypeId() {
        if (this.typeKey == null) return null;
        try {
            return Long.valueOf(this.typeKey);
        } catch (NumberFormatException e) {
            return null;
        }
    }
    public void setTypeId(Long typeId) {
        this.typeKey = typeId != null ? String.valueOf(typeId) : null;
    }
}
