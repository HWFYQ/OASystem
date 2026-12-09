package com.oacloud.process.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 审批催办记录 Entity - aoa_process_urge
 */
@Data
// 对应物理表 aoa_process_urge（每次催办落一行，用于催办次数统计与自动催办的冷却判断）
@TableName("aoa_process_urge")
public class ProcessUrge implements Serializable {

    // 序列化版本号
    private static final long serialVersionUID = 1L;

    // 主键 urge_id，数据库自增
    @TableId(value = "urge_id", type = IdType.AUTO)
    private Long urgeId;

    // 被催办的流程ID（aoa_process.process_id）
    // 自动催办就是按 (process_id + to_user_id + create_time) 判断"上次催办时间"，在冷却期内不再重复催
    private Long processId;

    /** 催办发起人 */
    // 手动催办时就是流程发起人；自动催办时是配置里的系统账号（oa.process.urge.system-user-id）
    private Long fromUserId;

    /** 被催办的审批人 */
    // 即催办发生时该流程当前节点的待审人，用来定位"该催谁"
    private Long toUserId;

    // 催办内容（用户填写的催促语，自动催办时是模板或 AI 生成的话术）
    private String content;

    // 催办时间：@JsonFormat 让前端拿到 "yyyy-MM-dd HH:mm:ss" 格式的北京时间字符串而不是时间戳
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date createTime;
}
