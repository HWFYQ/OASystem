package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmCommitLinkService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 提交联动 + 发布自动同步（定时轮询 Gitee，无 Webhook / 无公网依赖）
 */
@Tag(name = "提交联动", description = "commit ↔ 需求/缺陷 关联、Tag 变更清单与发布自动生成")
@RestController
@RequiredArgsConstructor
public class RdmCommitLinkController {

    private final RdmCommitLinkService linkService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "需求/缺陷的关联提交")
    @GetMapping("/api/rdm/git/commit-links")
    public R<List<Map<String, Object>>> links(@RequestParam String refType, @RequestParam Long refId,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(linkService.commitsFor(refType, refId));
    }

    @Operation(summary = "手动触发一次提交同步")
    @PostMapping("/api/rdm/git/commits/sync")
    public R<Map<String, Object>> sync(@RequestParam(required = false) Long repoId,
                                       @RequestHeader("X-User-Id") Long requesterId) {
        // 只是从 Git 拉取数据到本库，不是业务写操作，只读角色也能手动触发
        permissionGuard.require(requesterId, "rdm:project:read");
        if (repoId != null) return R.ok(linkService.syncRepo(repoId));
        linkService.syncAll();
        return R.ok(Map.of("triggered", true));
    }

    @Operation(summary = "仓库 Tag 列表")
    @GetMapping("/api/rdm/git/repos/{repoId}/tags")
    public R<List<Map<String, Object>>> tags(@PathVariable Long repoId,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(linkService.tags(repoId));
    }

    @Operation(summary = "预览两个 Tag 之间的提交变更清单")
    @GetMapping("/api/rdm/git/release-note/preview")
    public R<List<Map<String, Object>>> preview(@RequestParam Long repoId, @RequestParam String tag,
                                                @RequestParam(required = false) String previousTag,
                                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(linkService.previewNote(repoId, tag, previousTag));
    }

    @Operation(summary = "从 Tag 生成发布记录（自动变更清单）")
    @PostMapping("/api/rdm/dev/releases/sync")
    public R<Map<String, Object>> syncRelease(@RequestBody Map<String, Object> params,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        return R.ok(Map.of("releaseId", linkService.createReleaseFromTag(requesterId, params)));
    }
}
