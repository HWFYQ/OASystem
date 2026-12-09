package com.oacloud.process.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 审批任务实例 Entity - aoa_process_task
 * 一个节点可生成一条（单人）或多条（会签/或签）任务。
 *
 * status: PENDING待审 / PASSED通过 / REJECTED驳回 / TRANSFERRED已转办 / CANCELLED已作废
 */
@Data
// 对应表 aoa_process_task：一条记录 = "某流程 + 某节点 + 某审批人"的一个待办
@TableName("aoa_process_task")
public class ProcessTask implements Serializable {

    // 序列化版本号
    private static final long serialVersionUID = 1L;

    /* =============== 状态常量 =============== */
    // 下面这些常量就是 status 字段的全部合法值，业务代码用常量而不是直接写字符串，改值只需改这一处
    // PENDING：刚生成，等人处理（待办列表就是查 status = 'PENDING'）
    public static final String STATUS_PENDING    = "PENDING";
    // PASSED：该审批人点了通过
    public static final String STATUS_PASSED     = "PASSED";
    // REJECTED：该审批人点了驳回（流程随即结束）
    public static final String STATUS_REJECTED   = "REJECTED";
    // TRANSFERRED：已被转办给别人，这条任务作废但保留痕迹
    public static final String STATUS_TRANSFERRED = "TRANSFERRED";
    // CANCELLED：流程被撤回/终止/超时收敛时，未处理的任务统一置为这个状态
    public static final String STATUS_CANCELLED  = "CANCELLED";

    /* =============== 多人模式常量 =============== */
    // 与节点的 multi_mode 对应，任务生成时从节点复制过来，判定节点是否完结时按它决定规则
    // 单人审批：一个人处理完节点就完结
    public static final String MODE_SINGLE     = "SINGLE";
    // 会签：本节点所有人全部通过才算通过，任一人驳回即整体驳回
    public static final String MODE_ALL        = "ALL";
    // 或签：任一人通过即整体通过，其余同节点任务置为已作废
    public static final String MODE_ANY        = "ANY";
    // 依次审批：按 seq 从小到大逐个激活，前一个处理完才轮到下一个
    public static final String MODE_SEQUENTIAL = "SEQUENTIAL";

    // 主键 task_id，数据库自增
    @TableId(value = "task_id", type = IdType.AUTO)
    private Long taskId;

    /** 所属流程ID（对应 aoa_process.process_id）；一个流程会陆续产生多条任务，每条对应一个节点的一个人 */
    private Long processId;

    /** 节点编码 */
    // 与 aoa_process_node.node_code 对应，靠它把任务和节点配置（超时、多人模式）对上
    private String nodeCode;

    /** 节点名称 */
    // 生成任务时从节点配置复制一份，避免节点改名后历史任务的时间线跟着变
    private String nodeName;

    /** 审批人 */
    // 待审人的用户ID；"我待办的流程"就是按 assignee_id = 当前用户 + status = 'PENDING' 查
    private Long assigneeId;

    /** SINGLE / ALL / ANY / SEQUENTIAL */
    // 从节点配置复制的多人模式，决定节点完结的判定规则（见上面的 MODE_* 常量）
    private String multiMode;

    /** 依次审批顺序 */
    // 只有 SEQUENTIAL 模式有意义：从 1 开始，前一个处理完才激活下一个；其它模式都是 1
    private Integer seq;

    // 任务状态：PENDING/PASSED/REJECTED/TRANSFERRED/CANCELLED，取值见上面的 STATUS_* 常量
    // 注意库里列名就叫 status（不是 status_key），与主表 aoa_process.status_key 的命名不同
    private String status;

    /** pass / reject */
    // 处理结论，只有通过/驳回两种；转办、作废不写这个字段
    private String result;

    /** 审批意见 */
    // 驳回时必填（Service 里校验），通过时可空
    private String advice;

    /** 是否加签产生 */
    // 1 表示这条任务是"加签"临时加出来的，列表里可以打标记区分
    private Integer isAddSign;

    /** 加签发起人 */
    // 谁加的签，用于追溯；非加签任务为空
    private Long addedBy;

    // 超时截止时间：生成任务时按 当前时间 + 节点 timeout_hours 算出；
    // 定时扫描就是找 timeout_at < 现在 且 status = 'PENDING' 的任务
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date timeoutAt;

    // 任务生成时间（进入待办的那一刻）
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date createTime;

    // 任务处理完成时间；未处理的任务为空
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date finishTime;
}
