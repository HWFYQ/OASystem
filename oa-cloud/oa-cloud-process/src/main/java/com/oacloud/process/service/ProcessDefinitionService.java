package com.oacloud.process.service;

// 这两个实体 import 目前没有被本接口的签名直接用到（对外返回的都是 Map），属于历史遗留；
// 保留是为了不动代码，实现类里才真正用 ProcessNode / ProcessNodeLink
import com.oacloud.process.entity.ProcessNode;
import com.oacloud.process.entity.ProcessNodeLink;

import java.util.List;
import java.util.Map;

/**
 * 流程定义服务
 *
 * 负责「审批链可配置化」：
 *   - aoa_process_definition 流程定义（一种业务类型一套链）
 *   - aoa_process_node       节点（审批人策略 / 会签或签 / 超时）
 *   - aoa_process_node_link  连线与条件分支
 *
 * 所有校验与业务规则都在后端完成，前端只负责渲染与提交表单。
 */
// 接口只声明能力；校验（节点编码唯一、白名单取值、条件表达式语法）、级联清理、版本复制都在 Impl 里。
// 返回 List<Map>/Map 而不是实体：前端需要的是"解析后的可渲染结构"，不是数据库原样。
public interface ProcessDefinitionService {

    /** 流程定义列表（含节点数、节点摘要） */
    // 无入参：返回全部定义（含历史版本）。每项含 defId/defName/processType/version/status/nodeCount/nodeSummary。
    List<Map<String, Object>> listDefinitions();

    /** 流程定义详情（定义 + 节点 + 连线） */
    // 入参 defId；返回 {definition:{...}, nodes:[...], links:[...]} 三段，前端据此画流程图。
    // defId 不存在时抛业务异常（requireDefinition 校验）。
    Map<String, Object> getDefinition(Long defId);

    /** 新增流程定义 */
    // params 常用键：processType（业务类型）、defName（名称）、remark；
    // 返回新定义的 defId（自增主键），前端后续加节点/连线都要用它。
    // 同类型若已存在启用版本，实现类会按业务规则处理（避免两套链同时生效）。
    Long createDefinition(Map<String, Object> params);

    /** 修改流程定义 */
    // defId 指定改哪一条；params 里出现哪些字段就只改哪些（部分更新），没传的保持原值。
    void updateDefinition(Long defId, Map<String, Object> params);

    /** 启停流程定义 */
    // status：1 启用（新建流程可用这套链）、0/2 停用/历史。
    // 启用前会校验"该定义至少有一个审批节点"，没有节点不允许启用。
    void updateStatus(Long defId, Integer status);

    /**
     * 发布新版本：复制当前定义的节点与连线生成 version+1 的新定义行，
     * 原定义置为历史版本（status=2），在途流程继续按原行执行不受影响。
     *
     * @param defId 当前（启用中的）定义ID
     * @return 新版本定义ID
     */
    // 复制内容：定义主行 + 全部节点 + 全部连线；新行 parent_def_id 指向旧行 defId，形成版本链。
    // 在途流程不受影响的原因：每个流程实例发起时就把 defId 记在自己身上，不会跟着"当前生效版本"变。
    Long publishNewVersion(Long defId);

    /** 某业务类型的全部历史版本（按版本号倒序） */
    // 入参 processType（如 holiday）；返回每项 defId/version/status/createTime/publishedTime/nodeCount。
    List<Map<String, Object>> listVersions(String processType);

    /** 节点列表（approverUserIds / formPermission 已解析为对象，便于前端直接渲染） */
    // 入参 defId；按 sort_order 升序返回。
    // 解析内容：approverUserIds 的 JSON 串 → List<Long>，并补出 approverUserNames 中文名；
    //           formPermission 的 JSON 串 → Map<String,Object>。
    List<Map<String, Object>> listNodes(Long defId);

    /** 新增节点 */
    // params 常用键：nodeCode（同定义内唯一）、nodeName、nodeType(APPROVE/CC)、approverStrategy、
    //                approverRole、approverUserIds、multiMode、timeoutHours、timeoutAction、formPermission。
    // 返回新节点 nodeId；实现类会自动补一条"上一节点 → 本节点"的默认连线，让流程立刻能走通。
    Long createNode(Long defId, Map<String, Object> params);

    /** 修改节点 */
    // 只更新 params 里出现的字段；若改了 nodeCode，会同步更新所有连线里的 source/target 引用。
    void updateNode(Long defId, Long nodeId, Map<String, Object> params);

    /** 删除节点（同时清理关联连线并重排顺序） */
    // 级联：删掉所有 source/target 指向该节点的连线，并把剩余节点的 sort_order 重新连号。
    void deleteNode(Long defId, Long nodeId);

    /** 节点排序（批量，按传入顺序重排 sort_order 并重建默认线性连线） */
    // nodeCodes 的顺序即新顺序（下标 0 排最前）；实现类会按此顺序重写 sort_order，并重建相邻节点间的默认连线。
    void sortNodes(Long defId, List<String> nodeCodes);

    /** 连线列表（带前后节点名称，便于前端展示） */
    // 入参 defId；每项含 linkId/sourceNodeCode/targetNodeCode/conditionExpr/isDefault/sortOrder
    // 以及 sourceNodeName/targetNodeName（节点中文名，前端画箭头时直接当标签用）。
    List<Map<String, Object>> listLinks(Long defId);

    /** 新增连线 */
    // params 常用键：sourceNodeCode、targetNodeCode、conditionExpr、isDefault、sortOrder。
    // 若带 conditionExpr，会先用 ConditionEvaluator.validate 校验语法，非法直接拒绝保存。
    Long createLink(Long defId, Map<String, Object> params);

    /** 修改连线 */
    // 可改目标节点、条件表达式、是否默认分支；同样会校验条件表达式语法。
    void updateLink(Long defId, Long linkId, Map<String, Object> params);

    /** 删除连线 */
    // 只删这条流转路径，节点本身保留。
    void deleteLink(Long defId, Long linkId);

    /** 可选角色列表（approver_strategy=ROLE 时下拉用） */
    // 返回 [{roleCode:'DEPT_MANAGER', roleName:'部门经理'}, ...]，roleCode 会被存进节点的 approver_role。
    List<Map<String, Object>> roleOptions();
}
