package com.oacloud.task.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 通用关系 aoa_rel - 任务接收人
 * rel_type='TASK_USER'  source_id=task_id  target_id=user_id  status_key=接收人独立状态
 */
// @Data：Lombok 自动生成 getter/setter 等；@TableName：映射通用关联表 aoa_rel
@Data
@TableName("aoa_rel")
public class TaskRel implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 关系类型常量：任务-接收人（写入 rel_type 字段） */
    public static final String TYPE_TASK_USER = "TASK_USER";

    /** 关系记录主键，数据库自增 */
    @TableId(value = "rel_id", type = IdType.AUTO)
    private Long relId;

    /** 关系类型（本表只存 TASK_USER） */
    private String relType;

    /** 来源ID = 任务ID */
    private Long sourceId;

    /** 目标ID = 接收人用户ID */
    private Long targetId;

    /** 是否已读：0 未读 / 1 已读 */
    private Integer readFlag;

    /** 是否标星 */
    private Integer starFlag;

    /** 是否移入回收站 */
    private Integer trashFlag;

    /** 任务接收人独立状态 */
    private Integer statusKey;

    /** 排序值 */
    private Integer sortValue;

    /** 扩展 JSON 字段 */
    private String extra;

    /** 创建时间，JSON 输出为格式化字符串 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime createTime;

    /* ========== 兼容旧字段 ========== */

    public Long getPkId() { return this.relId; }
    public void setPkId(Long pkId) { this.relId = pkId; }

    public Long getTaskId() { return this.sourceId; }
    public void setTaskId(Long taskId) { this.sourceId = taskId; }

    public Long getTaskUserId() { return this.targetId; }
    public void setTaskUserId(Long taskUserId) { this.targetId = taskUserId; }

    public Integer getStatusId() { return this.statusKey; }
    public void setStatusId(Integer statusId) { this.statusKey = statusId; }
}
