package com.oacloud.process.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 流程统一表 Entity - 对应精简表 aoa_process
 * 合并了之前的 Holiday/Bursement/Evection/Overtime/Regular/Resign/Notepaper
 * 以及钱明细(DetailsBurse/EvectionMoney/Stay/Traffic)、审批历史 Reviewed
 *
 * 字段映射：
 *  - process_type: 'holiday'|'bursement'|'evection'|'overtime'|'regular'|'resign'|'notepaper'
 *  - status_key: 字典 dict_model='process_status' (1待审批 2审批中 3已通过 4已拒绝 5已完成)
 *  - form_json: 专属字段序列化（请假/报销/出差/加班/转正/离职/便签 各自表单）
 *  - money_json: 钱明细数组 [{type,name,money,time}] (报销/住宿/交通/出差补贴等)
 *  - review_flow: 审批历史 JSON 数组 [{userId, advice, status_key, time}]
 */
@Data
// 对应表 aoa_process：所有单据类型共用这一张表，靠 process_type 区分
@TableName("aoa_process")
public class Process implements Serializable {

    // 序列化版本号
    private static final long serialVersionUID = 1L;

    /* =============== 类型常量 =============== */
    // 这些常量就是 process_type 字段的全部取值；业务代码统一用常量，避免各处写字符串拼错
    // 请假
    public static final String TYPE_HOLIDAY    = "holiday";
    // 报销
    public static final String TYPE_BURSEMENT  = "bursement";
    // 出差
    public static final String TYPE_EVECTION   = "evection";
    // 加班
    public static final String TYPE_OVERTIME   = "overtime";
    // 转正
    public static final String TYPE_REGULAR    = "regular";
    // 离职
    public static final String TYPE_RESIGN     = "resign";
    // 便签（不是审批流，走独立的增删改接口）
    public static final String TYPE_NOTEPAPER  = "notepaper";
    // 工作汇报（由业务模块通过 BizProcessStarter 发起）
    public static final String TYPE_WORK_REPORT = "work_report";
    // 公文发文
    public static final String TYPE_OFFICIAL_OUTGOING = "official_outgoing";
    // 公文收文
    public static final String TYPE_OFFICIAL_INCOMING = "official_incoming";
    // 会议室预定
    public static final String TYPE_MEETING_ROOM = "meeting_room";
    // 办公用品领用
    public static final String TYPE_OFFICE_SUPPLIES = "office_supplies";
    // 考勤补卡（提交时要额外校验原打卡记录）
    public static final String TYPE_ATTENDANCE_PATCH = "attendance_patch";

    /* =============== 字段 =============== */

    // 主键 process_id，数据库自增。注意：各单据接口里的 holidayId/bursementId 等传的其实就是这个值
    @TableId(value = "process_id", type = IdType.AUTO)
    private Long processId;

    /** 流程类型 */
    // 取值见上面 TYPE_* 常量；决定 form_json 按哪套字段解析、走哪套审批链
    private String processType;

    /** 流程名称/标题 */
    // 列表与详情页显示的名字；用户没填时由 defaultName 生成"请假申请-时间戳"
    private String processName;

    /** 申请人用户ID */
    // "我发起的"就是按这个字段过滤；权限校验（能否看/改）也用它判断归属
    private Long userId;

    /** 部门ID */
    // 发起时按申请人所在部门写入；按部门统计、部门经理审批都依赖它
    private Long deptId;

    /** 流程状态key - 字典 process_status */
    // 1 待审批 / 2 审批中 / 3 已通过(历史口径) / 4 已驳回 / 5 已完成
    // 前端展示的中文名与颜色由后端查字典给出，不在前端硬编码
    private Integer statusKey;

    /** 当前待处理审批人 */
    // 会签节点会有多个待审人，这里只记其中一人（用于列表快速展示）；完整名单在任务表
    private Long currentApproverId;

    /** MANAGER / HR / FINANCE / ADMIN / LEADER */
    // 老字段：早期流程节点是写死的五级，现在用 currentNodeCode，这个字段仅为兼容历史数据保留
    private String currentApproverStage;

    /** 流程定义ID（可配置审批链） */
    // 指向发起时使用的那套审批链；改流程定义不会影响已发起的流程，因为这里记的是当时的 defId
    private Long defId;

    /** 发起时使用的流程定义版本（版本快照，避免改定义影响在途流程） */
    // 与 defId 配合：即使定义后来发布了新版本，在途流程仍按 defVersion 那一套推进
    private Integer defVersion;

    /** 当前节点编码（对应 aoa_process_node.node_code） */
    // 流程引擎推进时靠它找到当前节点配置（审批人策略、超时规则、多人模式）
    private String currentNodeCode;

    /** 催办次数 */
    // 每成功催办一次 +1；发起人详情页会显示"已催办 N 次"
    private Integer urgeCount;

    /** 申请时间 */
    // 统计、趋势、日期筛选都基于它；@JsonFormat 让它以 "yyyy-MM-dd HH:mm:ss" 输出给前端
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date applyTime;

    /** 结束时间 */
    // 流程走到终态（通过/驳回/终止）时写入；在途流程为空，算耗时时用"当前时间"兜底
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date endTime;

    /** 天数 */
    // 请假/出差用：请假天数或出差天数，条件分支可以按它判断（如 days >= 3 加一级审批）
    private Double days;

    /** 小时数 */
    // 加班用：加班时长（小时），条件分支可据此判断是否需要更高级别审批
    private Double hours;

    /** 总金额（报销/出差） */
    // 报销是所有明细金额之和；条件分支可据此判断（如 total_money > 5000 走总经理）
    private Double totalMoney;

    /** 表单专属字段 JSON */
    // 各单据的自有字段整体序列化成 JSON 存这里（请假：起止时间/类型/事由；报销：事由/明细说明…）
    // 读出来由 parseForm 解析成 Map，再按类型装配成老前端认识的字段名
    private String formJson;

    /** 钱明细 JSON 数组 [{type,name,money,time}] */
    // 报销/出差的明细行；读出来由 parseMoneyList 转成 List&lt;Map&gt;
    private String moneyJson;

    /** 经理意见 */
    // 老字段：把各节点的审批意见按节点分别存在固定列里，供老前端直接读
    // 新流程的完整历史在 reviewFlow 里，这里只是为了兼容旧页面
    private String managerAdvice;

    /** 人事意见 */
    private String personnelAdvice;

    /** 公司领导意见（请假等需要公司级终审的流程） */
    private String leaderAdvice;

    /** 财务意见 */
    private String financialAdvice;

    /** 行政意见（办公用品、会议室等行政类流程） */
    private String adminAdvice;

    /** 审批流 JSON 数组 [{userId, advice, status_key, time}] */
    // 完整审批历史：每次审批/转办/加签/催办/终止都往里追加一条，时间线就是按它渲染的
    // "我已办"统计也用 JSON_CONTAINS 在这个字段里查本人记录
    private String reviewFlow;

    /** 附件ID */
    // 早期单据只允许一个附件，所以这里只存一个文件ID；补卡等多附件场景存在 form_json 里
    private Long attachId;

    /* =============== 兼容旧字段别名 =============== */
    // 精简表把原来七张单据表合成 aoa_process，字段也改了名；下面这些 getter/setter 保留旧名字，
    // 老前端传 processUserId 这类字段时仍能被识别，内部直接读写新字段，避免两边同时改动

    /** processUserId -> userId */
    // 老接口返回的是 processUserId，这里让 Jackson 序列化时多出一个同值字段，老前端不用改
    public Long getProcessUserId() { return this.userId; }
    public void setProcessUserId(Long processUserId) { this.userId = processUserId; }

    /** processApplyTime -> applyTime */
    public Date getProcessApplyTime() { return this.applyTime; }
    public void setProcessApplyTime(Date processApplyTime) { this.applyTime = processApplyTime; }

    /** processEndTime -> endTime */
    public Date getProcessEndTime() { return this.endTime; }
    public void setProcessEndTime(Date processEndTime) { this.endTime = processEndTime; }

    /** processStatus -> statusKey */
    public Integer getProcessStatus() { return this.statusKey; }
    public void setProcessStatus(Integer processStatus) { this.statusKey = processStatus; }

    /** proFileId -> attachId */
    public Long getProFileId() { return this.attachId; }
    public void setProFileId(Long proFileId) { this.attachId = proFileId; }

    /** processDes -> (放 formJson) */
    // 老字段"流程说明"已并入 form_json；getter 固定返回 null、setter 什么都不做，
    // 只是为了让老前端传这个字段时不报"未知字段"错误
    public String getProcessDes() { return null; }
    public void setProcessDes(String ignore) { /* no-op, 不使用此字段 */ }
}
