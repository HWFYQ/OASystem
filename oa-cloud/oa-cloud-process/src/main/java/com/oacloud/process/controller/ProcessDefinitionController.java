package com.oacloud.process.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.process.service.ProcessDefinitionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 流程定义管理 Controller —— 审批链可配置化
 *
 * 对应三张表：
 *   aoa_process_definition  流程定义（一种业务类型一套审批链）
 *   aoa_process_node        节点（审批人策略 / 会签或签 / 超时规则）
 *   aoa_process_node_link   连线（含条件分支，决定驳回/通过后走哪条）
 *
 * 权限点：process:definition（系统管理员）
 * 说明：修改流程定义后，新建的流程按新链执行；在途流程仍按节点编码推进。
 *
 * 本类所有接口都是管理端操作，因此在每个方法开头统一调用 requireAdmin 做鉴权。
 */
@Tag(name = "流程定义管理", description = "审批链的节点、连线与条件分支配置")
// @RestController = @Controller + @ResponseBody，返回值自动转 JSON
@RestController
// 前缀 /api/process/definition，实际地址再拼上下文路径 /process
@RequestMapping("/api/process/definition")
// @RequiredArgsConstructor（Lombok）生成带 final 字段的构造器，Spring 构造器注入
@RequiredArgsConstructor
// 打开方法级参数校验（参数上加 @NotNull 之类注解时生效）；本类目前没用到，保留是为了与其它控制器一致
@Validated
public class ProcessDefinitionController {

    /** 流程定义服务：定义/节点/连线的增删改、版本发布与排序 */
    private final ProcessDefinitionService definitionService;
    /** 权限校验：本类全部接口都要求 process:definition（系统管理员） */
    private final PermissionGuard permissionGuard;

    /**
     * 统一权限校验入口：所有管理接口都先过这一关。
     * 没登录直接抛参数异常；登录了但没有 process:definition 权限由 PermissionGuard 抛无权限异常。
     */
    private Long requireAdmin(Long operatorId) {
        // 请求头里没有用户ID，说明没登录或是内部错误调用，直接拒绝
        if (operatorId == null) throw new IllegalArgumentException("用户未登录");
        // require 内部查 aoa_role_permission：没有 process:definition 时抛业务异常，请求到此为止
        permissionGuard.require(operatorId, "process:definition");
        // 把操作人ID返回去，个别方法后面还要用它（如记录修改人）
        return operatorId;
    }

    // ==================== 定义 ====================

    /** 流程定义列表：返回所有定义，每行附带节点数摘要，供管理页表格展示。 */
    @Operation(summary = "流程定义列表")
    @GetMapping("/list")
    public R<List<Map<String, Object>>> list(@RequestHeader("X-User-Id") Long operatorId) {
        // 先鉴权：没有 process:definition 权限时这里就会抛异常，后面不会执行
        requireAdmin(operatorId);
        // 每项含 defId、defName、processType、version、status、nodeCount 等
        return R.ok(definitionService.listDefinitions());
    }

    /** 流程定义详情：一次返回"定义 + 全部节点 + 全部连线"，前端据此画流程图。 */
    @Operation(summary = "流程定义详情（含节点与连线）")
    // {defId} 是路径变量：GET /api/process/definition/5
    @GetMapping("/{defId}")
    public R<Map<String, Object>> detail(
            @Parameter(description = "流程定义ID") @PathVariable Long defId,
            @RequestHeader("X-User-Id") Long operatorId) {
        requireAdmin(operatorId);
        // 返回 {definition:{...}, nodes:[...], links:[...]} 三段，前端一次拿全
        return R.ok(definitionService.getDefinition(defId));
    }

    /** 新增流程定义：只创建定义主行，节点和连线后续单独调用接口添加。 */
    @Operation(summary = "新增流程定义")
    // 类上已有前缀，这里空路径 = POST /api/process/definition
    @PostMapping
    public R<Map<String, Object>> create(
            @RequestBody Map<String, Object> params,
            @RequestHeader("X-User-Id") Long operatorId) {
        requireAdmin(operatorId);
        // params 里通常有 processType、defName、description；Service 会校验同类型是否已有启用版本
        Long defId = definitionService.createDefinition(params);
        // 新增接口把主键回给前端：后续添加节点/连线都要带这个 defId
        return R.ok(Map.of("defId", defId));
    }

    /** 修改流程定义：改名称、业务类型、描述等主表字段，不动节点连线。 */
    @Operation(summary = "修改流程定义")
    // @PutMapping：更新用 PUT，ID 走路径
    @PutMapping("/{defId}")
    public R<Void> update(
            @Parameter(description = "流程定义ID") @PathVariable Long defId,
            @RequestBody Map<String, Object> params,
            @RequestHeader("X-User-Id") Long operatorId) {
        requireAdmin(operatorId);
        // Service 只更新 params 里出现的字段，没传的保持不变
        definitionService.updateDefinition(defId, params);
        // 无 data，成功即可
        return R.ok();
    }

    /** 启停流程定义：status=1 启用（新建流程可用该链），status=2 停用（历史/废弃）。 */
    @Operation(summary = "启停流程定义")
    @PutMapping("/{defId}/status")
    public R<Void> updateStatus(
            @Parameter(description = "流程定义ID") @PathVariable Long defId,
            // 这里用查询参数 ?status=1 而不是请求体，因为是单个值
            @RequestParam Integer status,
            @RequestHeader("X-User-Id") Long operatorId) {
        requireAdmin(operatorId);
        // 启用前 Service 会检查"该定义是否至少有一个审批节点"，没有节点不许启用
        definitionService.updateStatus(defId, status);
        return R.ok();
    }

    /**
     * 发布新版本：把当前定义的节点和连线整体复制成 version+1 的新定义，
     * 老定义转成历史版本，已在途的流程仍指向老定义继续跑，互不干扰。
     */
    @Operation(summary = "发布新版本（复制节点与连线，原版本转为历史，在途流程不受影响）")
    @PostMapping("/{defId}/publish")
    public R<Map<String, Object>> publish(
            @Parameter(description = "流程定义ID") @PathVariable Long defId,
            @RequestHeader("X-User-Id") Long operatorId) {
        requireAdmin(operatorId);
        // 返回新版本的定义ID，前端可立刻跳去新版本继续编辑
        Long newDefId = definitionService.publishNewVersion(defId);
        return R.ok(Map.of("defId", newDefId));
    }

    /** 版本历史：按业务类型（如 holiday）查该类型的所有版本，版本号倒序。 */
    @Operation(summary = "某业务类型的版本历史（按版本号倒序）")
    @GetMapping("/versions")
    public R<List<Map<String, Object>>> versions(
            @Parameter(description = "流程类型，如 holiday") @RequestParam String processType,
            @RequestHeader("X-User-Id") Long operatorId) {
        requireAdmin(operatorId);
        // 每项含 defId、version、status、createTime、nodeCount，供"版本对比/回到旧版"用
        return R.ok(definitionService.listVersions(processType));
    }

    // ==================== 节点 ====================

    /** 节点列表：返回该定义下所有节点，审批人 ID 和字段权限已解析成对象，前端可直接渲染。 */
    @Operation(summary = "节点列表")
    @GetMapping("/{defId}/nodes")
    public R<List<Map<String, Object>>> listNodes(
            @Parameter(description = "流程定义ID") @PathVariable Long defId,
            @RequestHeader("X-User-Id") Long operatorId) {
        requireAdmin(operatorId);
        // 按 sortOrder 升序返回；审批人策略为"指定人"时会额外返回 approverUserNames 中文名
        return R.ok(definitionService.listNodes(defId));
    }

    /** 新增节点：节点编码在同一个定义内必须唯一，是流程推进时的定位依据。 */
    @Operation(summary = "新增节点")
    @PostMapping("/{defId}/nodes")
    public R<Map<String, Object>> createNode(
            @Parameter(description = "流程定义ID") @PathVariable Long defId,
            @RequestBody Map<String, Object> params,
            @RequestHeader("X-User-Id") Long operatorId) {
        requireAdmin(operatorId);
        // 新增后会自动建一条指向上一节点的默认连线，前端不用手动连
        return R.ok(Map.of("nodeId", definitionService.createNode(defId, params)));
    }

    /** 修改节点：可改审批人策略、会签/或签、超时规则、字段权限等。 */
    @Operation(summary = "修改节点")
    @PutMapping("/{defId}/nodes/{nodeId}")
    public R<Void> updateNode(
            @Parameter(description = "流程定义ID") @PathVariable Long defId,
            @Parameter(description = "节点ID") @PathVariable Long nodeId,
            @RequestBody Map<String, Object> params,
            @RequestHeader("X-User-Id") Long operatorId) {
        requireAdmin(operatorId);
        // 若改了 nodeCode，Service 会同步更新连线里的引用，避免连线指向不存在的节点
        definitionService.updateNode(defId, nodeId, params);
        return R.ok();
    }

    /** 删除节点：Service 里会连带清理该节点相关的连线，并重排剩余节点的顺序。 */
    @Operation(summary = "删除节点")
    // @DeleteMapping：删除用 DELETE，两个路径变量分别指定定义与节点
    @DeleteMapping("/{defId}/nodes/{nodeId}")
    public R<Void> deleteNode(
            @Parameter(description = "流程定义ID") @PathVariable Long defId,
            @Parameter(description = "节点ID") @PathVariable Long nodeId,
            @RequestHeader("X-User-Id") Long operatorId) {
        requireAdmin(operatorId);
        // 删除节点，并级联清理指向它的连线（都在 Service 里完成）
        definitionService.deleteNode(defId, nodeId);
        return R.ok();
    }

    /**
     * 节点排序：请求体直接是一个 nodeCodes 数组（如 ["start","manager","hr","end"]），
     * Service 会按数组顺序重写 sort_order，并重建节点之间的默认线性连线。
     */
    @Operation(summary = "节点排序")
    @PostMapping("/{defId}/nodes/sort")
    public R<Void> sortNodes(
            @Parameter(description = "流程定义ID") @PathVariable Long defId,
            // @RequestBody List<String>：请求体就是一个 JSON 数组，直接读成字符串列表
            @RequestBody List<String> nodeCodes,
            @RequestHeader("X-User-Id") Long operatorId) {
        requireAdmin(operatorId);
        // 数组顺序即新顺序：下标 0 排最前
        definitionService.sortNodes(defId, nodeCodes);
        return R.ok();
    }

    // ==================== 连线 ====================

    /** 连线列表：每条连线带前后节点名称，方便前端画箭头时直接显示标签。 */
    @Operation(summary = "连线列表")
    @GetMapping("/{defId}/links")
    public R<List<Map<String, Object>>> listLinks(
            @Parameter(description = "流程定义ID") @PathVariable Long defId,
            @RequestHeader("X-User-Id") Long operatorId) {
        requireAdmin(operatorId);
        // 每项含 linkId、fromNodeCode、toNodeCode、conditionExpr、isDefault
        return R.ok(definitionService.listLinks(defId));
    }

    /** 新增连线：指定 fromNodeCode → toNodeCode，可附加条件表达式实现条件分支。 */
    @Operation(summary = "新增连线")
    @PostMapping("/{defId}/links")
    public R<Map<String, Object>> createLink(
            @Parameter(description = "流程定义ID") @PathVariable Long defId,
            @RequestBody Map<String, Object> params,
            @RequestHeader("X-User-Id") Long operatorId) {
        requireAdmin(operatorId);
        // 若带 conditionExpr，Service 会用 ConditionEvaluator.validate 先校验语法，非法直接拒绝
        return R.ok(Map.of("linkId", definitionService.createLink(defId, params)));
    }

    /** 修改连线：改目标节点或条件表达式。 */
    @Operation(summary = "修改连线")
    @PutMapping("/{defId}/links/{linkId}")
    public R<Void> updateLink(
            @Parameter(description = "流程定义ID") @PathVariable Long defId,
            @Parameter(description = "连线ID") @PathVariable Long linkId,
            @RequestBody Map<String, Object> params,
            @RequestHeader("X-User-Id") Long operatorId) {
        requireAdmin(operatorId);
        // 只更新 params 里出现的字段（目标节点/条件表达式），没传的保持原值
        definitionService.updateLink(defId, linkId, params);
        return R.ok();
    }

    /** 删除连线：节点保留，只去掉这条流转路径。 */
    @Operation(summary = "删除连线")
    @DeleteMapping("/{defId}/links/{linkId}")
    public R<Void> deleteLink(
            @Parameter(description = "流程定义ID") @PathVariable Long defId,
            @Parameter(description = "连线ID") @PathVariable Long linkId,
            @RequestHeader("X-User-Id") Long operatorId) {
        requireAdmin(operatorId);
        definitionService.deleteLink(defId, linkId);
        return R.ok();
    }

    // ==================== 选项 ====================

    /** 可选角色列表：节点审批人策略选"按角色"时，前端用这份数据渲染下拉框。 */
    @Operation(summary = "可选角色列表（审批人策略=角色时使用）")
    @GetMapping("/role-options")
    public R<List<Map<String, Object>>> roleOptions(@RequestHeader("X-User-Id") Long operatorId) { // 当前操作人，进方法后先 requireAdmin 鉴权
        requireAdmin(operatorId);
        // 返回 [{roleCode:'DEPT_MANAGER', roleName:'部门经理'}, ...]，roleCode 存进节点的 approver_role
        return R.ok(definitionService.roleOptions());
    }
}
