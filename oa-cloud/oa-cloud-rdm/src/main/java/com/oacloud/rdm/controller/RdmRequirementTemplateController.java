package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmRequirementTemplateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 需求模板库：把"该写清楚什么"做成能直接套的东西，而不是一份没人看的规范。
 */
@Tag(name = "研发-需求模板")
@RestController
@RequestMapping("/api/rdm/requirement-templates")
@RequiredArgsConstructor
public class RdmRequirementTemplateController {

    private final RdmRequirementTemplateService templateService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "模板列表（按使用次数倒序）")
    @GetMapping
    public R<List<Map<String, Object>>> list(@RequestParam(required = false) String keyword,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:template");
        return R.ok(templateService.list(keyword));
    }

    @Operation(summary = "新建模板")
    @PostMapping
    public R<Map<String, Object>> create(@RequestBody Map<String, Object> params,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:template");
        return R.ok(Map.of("templateId", templateService.create(params, requesterId)));
    }

    @Operation(summary = "套用模板（返回模板内容并记一次使用）")
    @PostMapping("/{id}/apply")
    public R<Map<String, Object>> apply(@PathVariable Long id,
                                        @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:write");
        return R.ok(templateService.apply(id));
    }

    @Operation(summary = "删除模板")
    @DeleteMapping("/{id}")
    public R<Void> remove(@PathVariable Long id,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:template");
        templateService.remove(id);
        return R.ok();
    }
}