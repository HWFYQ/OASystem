package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmContractService;
import com.oacloud.rdm.service.RdmDelayRequestService;
import com.oacloud.rdm.service.RdmProjectService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 项目台账、项目成员、目标成本
 */
@Tag(name = "项目台账", description = "项目列表/详情/维护、成员管理、目标成本编制")
@RestController
@RequestMapping("/api/rdm/project")
@RequiredArgsConstructor
public class RdmProjectController {

    private final RdmProjectService projectService;
    private final RdmContractService contractService;
    private final RdmDelayRequestService delayService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "项目列表（含项目级汇总口径，view=ALL/MINE/PART/ACTIVE/OVERDUE）")
    @GetMapping
    public R<List<Map<String, Object>>> list(@RequestParam(required = false) String status,
                                             @RequestParam(required = false) String keyword,
                                             @RequestParam(required = false) String view,
                                             @RequestParam(required = false) String priority,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(projectService.list(requesterId, status, keyword, view, priority));
    }

    @Operation(summary = "项目台账导出(CSV)")
    @GetMapping("/export")
    public R<String> export(@RequestParam(required = false) String status,
                            @RequestParam(required = false) String keyword,
                            @RequestParam(required = false) String view,
                            @RequestParam(required = false) String priority,
                            @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(projectService.exportCsv(requesterId, status, keyword, view, priority));
    }

    @Operation(summary = "批量状态操作: ARCHIVE归档/TERMINATE终止/PAUSE暂停/COMPLETE完成")
    @PostMapping("/batch-status")
    public R<Map<String, Object>> batchStatus(@RequestBody Map<String, Object> params,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        @SuppressWarnings("unchecked")
        List<Number> raw = (List<Number>) params.get("projectIds");
        List<Long> ids = raw == null ? List.of() : raw.stream().map(Number::longValue).toList();
        int n = projectService.batchStatus(requesterId, ids, String.valueOf(params.get("action")));
        return R.ok(Map.of("updated", n));
    }

    @Operation(summary = "项目WBS任务树（可选按生命周期阶段过滤）")
    @GetMapping("/{projectId}/tasks")
    public R<List<Map<String, Object>>> tasks(@PathVariable Long projectId,
                                              @RequestParam(required = false) Long stageId,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(projectService.tasks(projectId, stageId));
    }

    @Operation(summary = "新增WBS任务(阶段/任务)")
    @PostMapping("/{projectId}/tasks")
    public R<Map<String, Object>> addTask(@PathVariable Long projectId,
                                          @RequestBody Map<String, Object> params,
                                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        return R.ok(Map.of("taskId", projectService.addTask(requesterId, projectId, params)));
    }

    @Operation(summary = "更新WBS任务")
    @PutMapping("/{projectId}/tasks/{taskId}")
    public R<Void> updateTask(@PathVariable Long projectId, @PathVariable Long taskId,
                              @RequestBody Map<String, Object> params,
                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        projectService.updateTask(requesterId, projectId, taskId, params);
        return R.ok();
    }

    @Operation(summary = "删除WBS任务(含子任务)")
    @DeleteMapping("/{projectId}/tasks/{taskId}")
    public R<Void> deleteTask(@PathVariable Long projectId, @PathVariable Long taskId,
                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        projectService.deleteTask(requesterId, projectId, taskId);
        return R.ok();
    }

    @Operation(summary = "项目里程碑")
    @GetMapping("/{projectId}/milestones")
    public R<List<Map<String, Object>>> milestones(@PathVariable Long projectId,
                                                   @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(projectService.milestones(projectId));
    }

    @Operation(summary = "项目动态")
    @GetMapping("/{projectId}/logs")
    public R<List<Map<String, Object>>> logs(@PathVariable Long projectId,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(projectService.logs(projectId));
    }

    @Operation(summary = "工时记录")
    @GetMapping("/{projectId}/worklogs")
    public R<List<Map<String, Object>>> worklogs(@PathVariable Long projectId,
                                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(projectService.worklogs(projectId));
    }

    @Operation(summary = "新增工时")
    @PostMapping("/{projectId}/worklogs")
    public R<Void> addWorklog(@PathVariable Long projectId, @RequestBody Map<String, Object> params,
                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        projectService.addWorklog(requesterId, projectId, params);
        return R.ok();
    }

    @Operation(summary = "删除工时")
    @DeleteMapping("/{projectId}/worklogs/{logId}")
    public R<Void> deleteWorklog(@PathVariable Long projectId, @PathVariable Long logId,
                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        projectService.deleteWorklog(requesterId, projectId, logId);
        return R.ok();
    }

    @Operation(summary = "资源负载(近30天工时)")
    @GetMapping("/{projectId}/workload")
    public R<List<Map<String, Object>>> workload(@PathVariable Long projectId,
                                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(projectService.workload(projectId));
    }

    @Operation(summary = "风险/问题")
    @GetMapping("/{projectId}/issues")
    public R<List<Map<String, Object>>> issues(@PathVariable Long projectId,
                                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(projectService.issues(projectId));
    }

    @Operation(summary = "新增风险/问题")
    @PostMapping("/{projectId}/issues")
    public R<Void> addIssue(@PathVariable Long projectId, @RequestBody Map<String, Object> params,
                            @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        projectService.addIssue(requesterId, projectId, params);
        return R.ok();
    }

    @Operation(summary = "更新风险/问题")
    @PutMapping("/{projectId}/issues/{issueId}")
    public R<Void> updateIssue(@PathVariable Long projectId, @PathVariable Long issueId,
                               @RequestBody Map<String, Object> params,
                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        projectService.updateIssue(requesterId, projectId, issueId, params);
        return R.ok();
    }

    @Operation(summary = "删除风险/问题")
    @DeleteMapping("/{projectId}/issues/{issueId}")
    public R<Void> deleteIssue(@PathVariable Long projectId, @PathVariable Long issueId,
                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        projectService.deleteIssue(requesterId, projectId, issueId);
        return R.ok();
    }

    @Operation(summary = "项目文档")
    @GetMapping("/{projectId}/docs")
    public R<List<Map<String, Object>>> docs(@PathVariable Long projectId,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(projectService.docs(projectId));
    }

    @Operation(summary = "登记文档")
    @PostMapping("/{projectId}/docs")
    public R<Void> addDoc(@PathVariable Long projectId, @RequestBody Map<String, Object> params,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        projectService.addDoc(requesterId, projectId, params);
        return R.ok();
    }

    @Operation(summary = "删除文档")
    @DeleteMapping("/{projectId}/docs/{docId}")
    public R<Void> deleteDoc(@PathVariable Long projectId, @PathVariable Long docId,
                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        projectService.deleteDoc(requesterId, projectId, docId);
        return R.ok();
    }

    @Operation(summary = "验收交付")
    @GetMapping("/{projectId}/acceptances")
    public R<List<Map<String, Object>>> acceptances(@PathVariable Long projectId,
                                                    @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(projectService.acceptances(projectId));
    }

    @Operation(summary = "登记验收")
    @PostMapping("/{projectId}/acceptances")
    public R<Void> addAcceptance(@PathVariable Long projectId, @RequestBody Map<String, Object> params,
                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        projectService.addAcceptance(requesterId, projectId, params);
        return R.ok();
    }

    @Operation(summary = "更新验收")
    @PutMapping("/{projectId}/acceptances/{acceptId}")
    public R<Void> updateAcceptance(@PathVariable Long projectId, @PathVariable Long acceptId,
                                    @RequestBody Map<String, Object> params,
                                    @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        projectService.updateAcceptance(requesterId, projectId, acceptId, params);
        return R.ok();
    }

    @Operation(summary = "删除验收")
    @DeleteMapping("/{projectId}/acceptances/{acceptId}")
    public R<Void> deleteAcceptance(@PathVariable Long projectId, @PathVariable Long acceptId,
                                    @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        projectService.deleteAcceptance(requesterId, projectId, acceptId);
        return R.ok();
    }

    @Operation(summary = "复盘报告")
    @GetMapping("/{projectId}/review")
    public R<Map<String, Object>> review(@PathVariable Long projectId,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(projectService.review(projectId));
    }

    @Operation(summary = "保存复盘报告")
    @PostMapping("/{projectId}/review")
    public R<Void> saveReview(@PathVariable Long projectId, @RequestBody Map<String, Object> params,
                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        projectService.saveReview(requesterId, projectId, params);
        return R.ok();
    }

    @Operation(summary = "项目详情")
    @GetMapping("/{projectId}")
    public R<Map<String, Object>> detail(@PathVariable Long projectId,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(projectService.detail(requesterId, projectId));
    }

    @Operation(summary = "新建项目")
    @PostMapping
    public R<Map<String, Object>> create(@RequestBody Map<String, Object> params,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        Long id = projectService.create(requesterId, params);
        return R.ok(Map.of("projectId", id));
    }

    @Operation(summary = "修改项目")
    @PutMapping("/{projectId}")
    public R<Void> update(@PathVariable Long projectId,
                          @RequestBody Map<String, Object> params,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        projectService.update(requesterId, projectId, params);
        return R.ok();
    }

    /** 挂起是处置手段，不是不管了：四要素缺一项，项目就成了没人认领的僵尸 */
    @Operation(summary = "登记挂起信息（原因/恢复条件/责任人/搁置成本）")
    @PutMapping("/{projectId}/suspend")
    public R<Void> updateSuspendInfo(@PathVariable Long projectId,
                                     @RequestBody(required = false) Map<String, Object> params,
                                     @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        projectService.updateSuspendInfo(requesterId, projectId, params == null ? Map.of() : params);
        return R.ok();
    }

    /* ==================== 延期申请：改基线必须走审批 ==================== */

    @Operation(summary = "提交项目延期申请（新日期必须晚于基线承诺）")
    @PostMapping("/{projectId}/delay-request")
    public R<Long> applyDelay(@PathVariable Long projectId,
                              @RequestBody(required = false) Map<String, Object> params,
                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        Map<String, Object> p = params == null ? Map.of() : params;
        String newEnd = p.get("newEnd") == null ? null : String.valueOf(p.get("newEnd"));
        String reason = p.get("reason") == null ? null : String.valueOf(p.get("reason"));
        String impact = p.get("impact") == null ? null : String.valueOf(p.get("impact"));
        return R.ok(delayService.apply(requesterId, projectId, newEnd, reason, impact));
    }

    @Operation(summary = "项目延期申请记录（改过几次、谁批的）")
    @GetMapping("/{projectId}/delay-request")
    public R<List<Map<String, Object>>> delayList(@PathVariable Long projectId,
                                                  @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(delayService.list(requesterId, projectId));
    }

    @Operation(summary = "审批通过：改计划并冻结新基线")
    @PostMapping("/delay-request/{reqId}/approve")
    public R<Void> approveDelay(@PathVariable Long reqId,
                                @RequestBody(required = false) Map<String, Object> params,
                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        delayService.approve(requesterId, reqId,
                params == null || params.get("note") == null ? null : String.valueOf(params.get("note")));
        return R.ok();
    }

    @Operation(summary = "驳回延期申请（必须说明理由）")
    @PostMapping("/delay-request/{reqId}/reject")
    public R<Void> rejectDelay(@PathVariable Long reqId,
                               @RequestBody(required = false) Map<String, Object> params,
                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        delayService.reject(requesterId, reqId,
                params == null || params.get("note") == null ? null : String.valueOf(params.get("note")));
        return R.ok();
    }

    @Operation(summary = "变更项目状态")
    @PostMapping("/{projectId}/status")
    public R<Void> changeStatus(@PathVariable Long projectId,
                                @RequestBody Map<String, Object> params,
                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        projectService.changeStatus(requesterId, projectId, String.valueOf(params.get("status")));
        return R.ok();
    }

    @Operation(summary = "项目成员")
    @GetMapping("/{projectId}/members")
    public R<List<Map<String, Object>>> members(@PathVariable Long projectId,
                                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(projectService.members(projectId));
    }

    @Operation(summary = "增加项目成员")
    @PostMapping("/{projectId}/members")
    public R<Void> addMember(@PathVariable Long projectId,
                             @RequestBody Map<String, Object> params,
                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        projectService.addMember(requesterId, projectId, params);
        return R.ok();
    }

    @Operation(summary = "移除项目成员")
    @DeleteMapping("/{projectId}/members/{memberId}")
    public R<Void> removeMember(@PathVariable Long projectId,
                                @PathVariable Long memberId,
                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        projectService.removeMember(requesterId, projectId, memberId);
        return R.ok();
    }

    @Operation(summary = "目标成本明细（含实际发生）")
    @GetMapping("/{projectId}/budget")
    public R<List<Map<String, Object>>> budget(@PathVariable Long projectId,
                                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:budget:read");
        return R.ok(projectService.budget(projectId));
    }

    @Operation(summary = "编制目标成本（整体覆盖）")
    @PostMapping("/{projectId}/budget")
    public R<Void> saveBudget(@PathVariable Long projectId,
                              @RequestBody Map<String, Object> params,
                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:budget:write");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) params.get("items");
        String reason = params.get("changeReason") == null ? null : String.valueOf(params.get("changeReason"));
        projectService.saveBudget(requesterId, projectId, items, reason);
        return R.ok();
    }

    @Operation(summary = "成本流水")
    @GetMapping("/{projectId}/ledger")
    public R<List<Map<String, Object>>> ledger(@PathVariable Long projectId,
                                               @RequestParam(required = false) Long subjectId,
                                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:cost:read");
        return R.ok(contractService.ledger(projectId, subjectId));
    }
}
