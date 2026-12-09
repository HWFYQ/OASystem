package com.oacloud.process.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;

/**
 * 流程节点定义 Entity - aoa_process_node
 *
 * approver_strategy:
 *   DEPT_MANAGER   申请人直属部门经理
 *   ROLE           按角色码（approver_role）选人
 *   SPECIFIC       指定人（approver_user_ids）
 *   COMPANY_LEADER 公司领导
 *
 * multi_mode:
 *   SINGLE     单人审批
 *   ALL        会签（所有人都要通过）
 *   ANY        或签（任一人通过即通过）
 *   SEQUENTIAL 依次审批（按 seq 顺序逐个审）
 */
@Data
// 对应表 aoa_process_node：一条记录 = 某套审批链里的一个环节
@TableName("aoa_process_node")
public class ProcessNode implements Serializable {

    // 序列化版本号
    private static final long serialVersionUID = 1L;

    // 主键 node_id，数据库自增
    @TableId(value = "node_id", type = IdType.AUTO)
    private Long nodeId;

    /** 所属流程定义 */
    // 指向 aoa_process_definition.def_id，同一套定义下的节点按 sort_order 串成一条链
    private Long defId;

    /** 节点编码 */
    // 例：manager / hr / finance / admin / leader；同一套定义内唯一，是流程推进时的定位键
    // 流程实例的 current_node_code、任务的 node_code、连线的 source/target 都用它
    private String nodeCode;

    /** 节点名称 */
    // 给用户看的中文名，如"部门经理审批"；时间线上显示的就是它
    private String nodeName;

    /** APPROVE审批 / CC抄送 */
    // APPROVE 会生成审批任务、阻断流转；CC 只写抄送记录，审完直接进入下一节点
    // 字段非空校验：controller 的 createNode 会限制只能传这两个值
    private String nodeType;

    /** 审批人解析策略 */
    // DEPT_MANAGER 找部门经理 / ROLE 按角色找 / SPECIFIC 指定人 / COMPANY_LEADER 公司领导
    // 空值非法；取值域由 ProcessDefinitionServiceImpl.STRATEGIES 白名单校验
    private String approverStrategy;

    /** strategy=ROLE 时的角色码 */
    // 例：DEPT_MANAGER、FINANCE、HR；对应 aoa_role_.role_code
    private String approverRole;

    /** strategy=SPECIFIC 时的用户ID数组 JSON */
    // 库里存的是字符串 "[1001,1002]"，读出后由 parseLongList 转成 List<Long>；列表接口还会补出中文名
    private String approverUserIds;

    /** SINGLE / ALL / ANY / SEQUENTIAL */
    // 多人审批方式：会签(ALL)全部通过才算过，或签(ANY)任一人通过即过，依次(SEQUENTIAL)按 seq 逐个审
    private String multiMode;

    /** 节点级表单权限 JSON：形如 {"amount":"hide","reason":"edit"}，值为 read/edit/hide，决定该节点能看/改哪些字段 */
    // 这三个值以外的内容会被忽略；hide 的字段在 getProcessForm 返回前直接剔除
    private String formPermission;

    /** 超时小时数：任务生成后超过这么多小时没处理就触发 timeoutAction，为空表示不设超时 */
    // 任务生成时会按"当前时间 + timeoutHours"算出 task.timeout_at，定时扫描靠它找超时任务
    private Integer timeoutHours;

    /** 超时动作：PASS 自动通过 / REJECT 自动驳回 / TRANSFER_UP 上送给上级处理 */
    // 取值域由 TIMEOUT_ACTIONS 白名单校验；TRANSFER_UP 找不到上级时按"不动"处理，避免流程卡死
    private String timeoutAction;

    /** 允许转办 */
    // 1 允许、0 不允许。为 0 时 transferProcess 会拒绝操作
    private Integer allowTransfer;

    /** 允许加签 */
    // 1 允许、0 不允许。为 0 时 addSignProcess 会拒绝操作
    private Integer allowAddSign;

    /** 节点顺序 */
    // 从 1 开始；sortNodes 会按前端传的 nodeCodes 数组顺序整体重写这个值
    private Integer sortOrder;
}
