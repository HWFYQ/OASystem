package com.oacloud.task.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 任务实体 - 对应精简表 aoa_task
 * 日志字段(原 aoa_task_logger) 放 extra JSON 数组：[{title,desc,status,userId,time}]
 * 任务接收人(原 aoa_task_user) 放 aoa_rel rel_type='TASK_USER' 每个接收人独立 status_key
 */
// @Data：Lombok 注解，自动生成 getter/setter/toString/equals/hashCode
// @TableName("aoa_task")：MyBatis-Plus 实体与数据库表的映射声明
@Data
@TableName("aoa_task")
public class Task implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 主键ID，数据库自增 */
    // @TableId(type = IdType.AUTO)：主键映射 + 自增策略
    @TableId(value = "task_id", type = IdType.AUTO)
    private Long taskId;

    /** 任务标题 */
    private String taskTitle;

    /** 任务描述 */
    private String taskDescribe;

    /** 发布人用户ID */
    private Long taskUserId;

    /** 类型key - 字典 dict_model='task_type' */
    private Integer typeKey;

    /** 状态key - 字典 dict_model='task_status' */
    private Integer statusKey;

    /** 发布时间 */
    // @JsonFormat：序列化为 JSON 时按指定格式与时区输出日期，前端拿到的即是格式化字符串
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date taskPublishTime;

    /** 结束时间（截止） */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date taskEndTime;

    /**
     * 完成时间：状态首次进入「已完成(32)」的时刻。
     * 撤销完成时置空，避免「完成→撤销→再完成」保留旧时间，也避免撤销后仍被算作按期完成。
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date taskFinishTime;

    /** 任务提成 */
    private String taskTicheng;

    /** 是否已取消 */
    private Boolean taskIsCancel;

    /** 任务结束后反馈 */
    private String tick;

    /** 附件ID数组 JSON */
    private String attachIds;

    /** 扩展 JSON：
     *  - comments: 日志/评论数组 [{loggerTitle, taskDescribe, status, userId, time}]
     *  - faultId: 过错ID（原字段）
     */
    private String extra;

    /* ========== 兼容旧字段别名 ========== */

    /** statusId -> statusKey */
    public Integer getStatusId() { return this.statusKey; }
    public void setStatusId(Integer statusId) { this.statusKey = statusId; }

    /** typeId -> typeKey */
    public Long getTypeId() { return this.typeKey != null ? this.typeKey.longValue() : null; }
    public void setTypeId(Long typeId) { this.typeKey = typeId != null ? typeId.intValue() : null; }

    /** faultId -> extra.faultId */
    public Long getFaultId() { return null; }
    public void setFaultId(Long ignore) { /* no-op, 额外存 extra */ }
}
