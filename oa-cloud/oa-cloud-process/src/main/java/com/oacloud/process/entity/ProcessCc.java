package com.oacloud.process.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 流程抄送 Entity - aoa_process_cc
 *
 * <p>一条记录 = 某个流程抄送给某个人。抄送人只看不改，不占审批节点，不影响流程流转。</p>
 */
@Data
// 对应表 aoa_process_cc，列：cc_id / process_id / user_id / node_code / is_read / read_time / create_time
@TableName("aoa_process_cc")
public class ProcessCc implements Serializable {

    // 序列化版本号
    private static final long serialVersionUID = 1L;

    // 主键 cc_id，数据库自增；注意这不是流程ID，标记已读时用的就是它
    @TableId(value = "cc_id", type = IdType.AUTO)
    private Long ccId;

    /** 被抄送的流程ID（对应 aoa_process.process_id） */
    // 抄送表只存流程ID，列表展示需要的流程名称/类型/申请人要回查 aoa_process
    private Long processId;

    /** 被抄送人 */
    // 当前用户查"抄送我的"就是按 user_id = 当前用户 过滤
    private Long userId;

    /** 触发抄送的节点编码，为空表示全程抄送（任何节点变更都通知） */
    // 非空时表示"从该节点之后才抄送"，流程还没走到这个节点时抄送人暂时看不到
    private String nodeCode;

    /** 是否已读：0 未读、1 已读（顶栏红点数就是按 0 统计的） */
    // 前端点一下 or 点"全部已读"时置 1，同时写 read_time
    private Integer isRead;

    // 已读时间：未读时为空。@JsonFormat 让它以 "yyyy-MM-dd HH:mm:ss" 输出，
    // timezone = GMT+8 保证不管服务器在哪个时区都按北京时间显示
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date readTime;

    // 抄送时间（这条抄送是何时产生的）。补写的历史数据会用它存申请时间，避免排序时全挤在一起
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date createTime;
}
