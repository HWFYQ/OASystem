package com.oacloud.rdm.controller;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmStageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 项目生命周期：七阶段时间轴、阶段门禁、阶段产出物、追溯链。
 *
 * <p>对外只下发已算好的结论（阶段状态、门禁结论、检查项证据、进度、覆盖率），
 * 前端不做任何业务判断。</p>
 */
@Tag(name = "研发-项目生命周期")
@RestController
@RequestMapping("/api/rdm")
@RequiredArgsConstructor
public class RdmStageController {

    private final RdmStageService stageService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "七阶段时间轴（含准入/准出门禁与产出物完成度）")
    @GetMapping("/project/{id}/stages")
    public R<List<Map<String, Object>>> timeline(@PathVariable Long id,
                                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(stageService.timeline(requesterId, id));
    }

    @Operation(summary = "按模板初始化七阶段（WATERFULL/AGILE）")
    @PostMapping("/project/{id}/stages/init")
    public R<Void> init(@PathVariable Long id,
                        @RequestParam(required = false, defaultValue = "WATERFULL") String template,
                        @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        stageService.init(requesterId, id, template);
        return R.ok();
    }

    @Operation(summary = "重新执行全部门禁校验")
    @PostMapping("/project/{id}/stages/recheck")
    public R<List<Map<String, Object>>> recheck(@PathVariable Long id,
                                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(stageService.recheck(requesterId, id));
    }

    @Operation(summary = "阶段详情（门禁检查项 + 产出物清单 + 建议产出物）")
    @GetMapping("/stages/{stageId}")
    public R<Map<String, Object>> stageDetail(@PathVariable Long stageId,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(stageService.stageDetail(requesterId, stageId));
    }

    @Operation(summary = "阶段内的业务对象清单（门禁结论的源头数据）")
    @GetMapping("/stages/{stageId}/objects")
    public R<List<Map<String, Object>>> stageObjects(@PathVariable Long stageId,
                                                     @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(stageService.stageObjects(requesterId, stageId));
    }

    @Operation(summary = "登记阶段产出物")
    @PostMapping("/stages/{stageId}/deliverables")
    public R<Map<String, Object>> addDeliverable(@PathVariable Long stageId,
                                                 @RequestBody Map<String, Object> params,
                                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        return R.ok(Map.of("deliverableId", stageService.addDeliverable(requesterId, stageId, params)));
    }

    @Operation(summary = "从任务登记产出物：阶段归属由任务带出，员工不用先找阶段")
    @PostMapping("/tasks/{taskId}/deliverables")
    public R<Map<String, Object>> addDeliverableByTask(@PathVariable Long taskId,
                                                       @RequestBody Map<String, Object> params,
                                                       @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:deliverable:submit");
        return R.ok(Map.of("deliverableId", stageService.addDeliverableByTask(requesterId, taskId, params)));
    }

    @Operation(summary = "提交产出物审批（走流程中心；打回后可再次提交，版本号递增并留档）")
    @PostMapping("/deliverables/{id}/submit")
    public R<Map<String, Object>> submitDeliverable(@PathVariable Long id,
                                                    @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:deliverable:submit");
        return R.ok(stageService.submitDeliverable(requesterId, id));
    }

    /** 员工看自己交过什么、哪些被打回要重做 */
    @Operation(summary = "我的交付物：我提交或负责的产出物（被打回的排最前）")
    @GetMapping("/deliverables/mine")
    public R<List<Map<String, Object>>> myDeliverables(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:deliverable:submit");
        return R.ok(stageService.mine(requesterId));
    }

    /** 项目经理看有哪些东西等着他审 */
    @Operation(summary = "待我审批：我担任项目经理的项目下、处于审批中的产出物")
    @GetMapping("/deliverables/pending")
    public R<List<Map<String, Object>>> pendingDeliverables(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:deliverable:approve");
        return R.ok(stageService.pending(requesterId));
    }

    /** 阶段计划调整：改完自动冻结新基线，否则改一下日期，阶段级逾期就凭空消失了 */
    @Operation(summary = "调整阶段计划日期（自动冻结新基线）")
    @PutMapping("/stages/{id}/plan")
    public R<Void> updateStagePlan(@PathVariable Long id,
                                   @RequestBody(required = false) Map<String, Object> params,
                                   @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        Map<String, Object> p = params == null ? Map.of() : params;
        stageService.updateStagePlan(requesterId, id,
                p.get("planStart") == null ? null : String.valueOf(p.get("planStart")),
                p.get("planEnd") == null ? null : String.valueOf(p.get("planEnd")));
        return R.ok();
    }

    /** 项目经理回看自己批过什么、批的什么意见 */
    @Operation(summary = "我审批过的：我批过通过或打回的产出物（按审批时间倒序）")
    @GetMapping("/deliverables/reviewed")
    public R<List<Map<String, Object>>> reviewedDeliverables(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:deliverable:approve");
        return R.ok(stageService.reviewed(requesterId));
    }

    /** 打回重传时若换不了文件，等于把同一份东西原样再交一遍 */
    @Operation(summary = "给产出物挂附件（仅草稿/被打回状态可更换）")
    @PostMapping("/deliverables/{id}/files")
    public R<Void> attachDeliverableFile(@PathVariable Long id,
                                         @RequestBody(required = false) Map<String, Object> params,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:deliverable:submit");
        Map<String, Object> p = params == null ? Map.of() : params;
        Long fileId = p.get("fileId") == null ? null : Long.valueOf(String.valueOf(p.get("fileId")));
        if (fileId == null) throw new BusinessException("缺少 fileId");
        stageService.attachFile(requesterId, id, fileId);
        return R.ok();
    }

    @Operation(summary = "解绑产出物附件（只解除关联，不删文件中心的文件）")
    @DeleteMapping("/deliverables/{id}/files/{fileId}")
    public R<Void> detachDeliverableFile(@PathVariable Long id, @PathVariable Long fileId,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:deliverable:submit");
        stageService.detachFile(requesterId, id, fileId);
        return R.ok();
    }

    @Operation(summary = "产出物版本留档（倒序，最新在前）")
    @GetMapping("/deliverables/{id}/versions")
    public R<List<Map<String, Object>>> deliverableVersions(@PathVariable Long id,
                                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:deliverable:submit");
        return R.ok(stageService.versions(requesterId, id));
    }

    @Operation(summary = "审批产出物（result=pass/reject）")
    @PostMapping("/deliverables/{id}/approve")
    public R<Void> approveDeliverable(@PathVariable Long id,
                                      @RequestBody(required = false) Map<String, Object> params,
                                      @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:deliverable:approve");
        Map<String, Object> p = params == null ? Map.of() : params;
        boolean pass = !"reject".equalsIgnoreCase(String.valueOf(p.get("result")));
        stageService.approveDeliverable(requesterId, id, pass,
                p.get("advice") == null ? "" : String.valueOf(p.get("advice")));
        return R.ok();
    }

    @Operation(summary = "删除产出物")
    @DeleteMapping("/deliverables/{id}")
    public R<Void> removeDeliverable(@PathVariable Long id,
                                     @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        stageService.removeDeliverable(requesterId, id);
        return R.ok();
    }

    @Operation(summary = "建立追溯关系")
    @PostMapping("/project/{id}/trace/link")
    public R<Void> link(@PathVariable Long id,
                        @RequestBody Map<String, Object> params,
                        @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        stageService.link(requesterId, id, params);
        return R.ok();
    }

    @Operation(summary = "解除追溯关系")
    @PostMapping("/project/{id}/trace/unlink")
    public R<Void> unlink(@PathVariable Long id,
                          @RequestBody Map<String, Object> params,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        stageService.unlink(requesterId, id, params);
        return R.ok();
    }

    @Operation(summary = "需求追溯矩阵（需求→任务/用例/缺陷/提交）")
    @GetMapping("/project/{id}/trace/matrix")
    public R<List<Map<String, Object>>> traceMatrix(@PathVariable Long id,
                                                    @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(stageService.traceMatrix(requesterId, id));
    }
}
