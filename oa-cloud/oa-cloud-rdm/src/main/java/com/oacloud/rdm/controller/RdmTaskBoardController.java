package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmTaskBoardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 项目任务看板（任务管理 -> 项目任务）:
 * 跨项目执行明细 / 进度履历 / 批量指派与归档
 */
@Tag(name = "项目任务看板", description = "跨项目任务列表、WBS 树数据、进度履历、批量操作")
@RestController
@RequestMapping("/api/rdm/task-board")
@RequiredArgsConstructor
public class RdmTaskBoardController {

    private final RdmTaskBoardService boardService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "项目选择器: 可见项目列表")
    @GetMapping("/projects")
    public R<List<Map<String, Object>>> projects(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:task:read");
        return R.ok(boardService.projects(requesterId));
    }

    @Operation(summary = "执行明细列表(tab=ALL/MINE/ASSIGNED/UNFINISHED/ACTIVE/DONE/OVERDUE/UNARCHIVED/ARCHIVED; 传 current+size 返回 {records,total} 分页结构)")
    @GetMapping("/list")
    public R<Object> list(@RequestParam(required = false) Long projectId,
                          @RequestParam(required = false, defaultValue = "ALL") String tab,
                          @RequestParam(required = false) String keyword,
                          @RequestParam(required = false) String status,
                          @RequestParam(required = false) String priority,
                          @RequestParam(required = false) Long ownerId,
                          @RequestParam(required = false) Long parentTaskId,
                          @RequestParam(required = false) Long current,
                          @RequestParam(required = false) Long size,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:task:read");
        if (current != null && size != null) {
            return R.ok(boardService.page(requesterId, projectId, tab, keyword, status, priority, ownerId, parentTaskId, current, size));
        }
        return R.ok(boardService.list(requesterId, projectId, tab, keyword, status, priority, ownerId, parentTaskId));
    }

    @Operation(summary = "任务详情")
    @GetMapping("/{taskId}")
    public R<Map<String, Object>> detail(@PathVariable Long taskId,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:task:read");
        return R.ok(boardService.detail(taskId));
    }

    @Operation(summary = "更新进度(写履历并自动汇总阶段进度)")
    @PostMapping("/{taskId}/progress")
    public R<Map<String, Object>> progress(@PathVariable Long taskId,
                                           @RequestBody Map<String, Object> params,
                                           @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:task:update");
        return R.ok(boardService.recordProgress(requesterId, taskId, params));
    }

    @Operation(summary = "任务关联全景: 需求来源 / 关联缺陷 / 产出物 / 所属阶段 + 可选阶段列表")
    @GetMapping("/{taskId}/relations")
    public R<Map<String, Object>> relations(@PathVariable Long taskId,
                                            @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:task:read");
        return R.ok(boardService.relations(taskId));
    }

    @Operation(summary = "设置任务所属阶段(产出物按它归到项目详情的阶段清单; 传 null 解绑)")
    @PutMapping("/{taskId}/stage")
    public R<Map<String, Object>> setStage(@PathVariable Long taskId,
                                           @RequestBody Map<String, Object> params,
                                           @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        Object raw = params.get("stageId");
        Long stageId = raw == null || String.valueOf(raw).isBlank() ? null : Long.valueOf(String.valueOf(raw));
        return R.ok(boardService.setStage(requesterId, taskId, stageId));
    }

    @Operation(summary = "进度履历")
    @GetMapping("/{taskId}/history")
    public R<List<Map<String, Object>>> history(@PathVariable Long taskId,
                                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:task:read");
        return R.ok(boardService.history(taskId));
    }

    @Operation(summary = "任务附件列表")
    @GetMapping("/{taskId}/files")
    public R<List<Map<String, Object>>> files(@PathVariable Long taskId,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:task:read");
        return R.ok(boardService.files(taskId));
    }

    @Operation(summary = "挂载任务附件（fileId 来自 /api/file/upload 的返回）")
    @PostMapping("/{taskId}/files")
    public R<List<Map<String, Object>>> addFile(@PathVariable Long taskId,
                                                @RequestBody Map<String, Object> params,
                                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:task:update");
        Long fileId = params.get("fileId") == null ? null : Long.valueOf(String.valueOf(params.get("fileId")));
        String category = params.get("category") == null ? null : String.valueOf(params.get("category"));
        return R.ok(boardService.addFile(requesterId, taskId, fileId, category));
    }

    @Operation(summary = "移除任务附件（只解绑关联，不删文件中心的文件）")
    @DeleteMapping("/{taskId}/files/{fileId}")
    public R<List<Map<String, Object>>> removeFile(@PathVariable Long taskId,
                                                   @PathVariable Long fileId,
                                                   @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:task:update");
        return R.ok(boardService.removeFile(requesterId, taskId, fileId));
    }

    @Operation(summary = "批量归档")
    @PostMapping("/batch-archive")
    public R<Map<String, Object>> batchArchive(@RequestBody Map<String, Object> params,
                                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        List<Long> ids = idList(params.get("taskIds"));
        return R.ok(Map.of("updated", boardService.batchArchive(requesterId, ids)));
    }

    @Operation(summary = "批量指派(负责人/指派人)")
    @PostMapping("/batch-assign")
    public R<Map<String, Object>> batchAssign(@RequestBody Map<String, Object> params,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        List<Long> ids = idList(params.get("taskIds"));
        Long ownerId = params.get("ownerId") == null || String.valueOf(params.get("ownerId")).isBlank()
                ? null : Long.valueOf(String.valueOf(params.get("ownerId")));
        Long assignerId = params.get("assignerId") == null || String.valueOf(params.get("assignerId")).isBlank()
                ? null : Long.valueOf(String.valueOf(params.get("assignerId")));
        return R.ok(Map.of("updated", boardService.batchAssign(requesterId, ids, ownerId, assignerId)));
    }

    @Operation(summary = "批量归入阶段(历史任务没有阶段归属时批量指定一次)")
    @PostMapping("/batch-stage")
    public R<Map<String, Object>> batchSetStage(@RequestBody Map<String, Object> params,
                                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        Object raw = params.get("stageId");
        Long stageId = raw == null || String.valueOf(raw).isBlank() ? null : Long.valueOf(String.valueOf(raw));
        return R.ok(Map.of("updated", boardService.batchSetStage(requesterId, idList(params.get("taskIds")), stageId)));
    }

    private List<Long> idList(Object raw) {
        if (!(raw instanceof List<?> list)) return List.of();
        return list.stream().map(v -> Long.valueOf(String.valueOf(v))).toList();
    }
}
