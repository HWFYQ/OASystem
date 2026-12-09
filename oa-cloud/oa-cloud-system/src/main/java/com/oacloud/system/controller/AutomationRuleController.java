package com.oacloud.system.controller;

import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import com.oacloud.system.service.AutomationRuleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 自动化规则：可视化 IFTTT「当 X 满足时执行 Y」。
 */
@Tag(name = "自动化规则", description = "规则配置、启停、立即执行与执行日志")
@RestController
@RequestMapping("/api/system/automation-rules")
@RequiredArgsConstructor
public class AutomationRuleController {

    private final AutomationRuleService automationRuleService;

    @Operation(summary = "触发条件与动作的可选项（供前端渲染参数表单）")
    @GetMapping("/options")
    public R<Map<String, Object>> options(@RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(automationRuleService.options());
    }

    @Operation(summary = "规则列表分页")
    @GetMapping("/page")
    public R<PageResult<Map<String, Object>>> page(
            @RequestParam(defaultValue = "1") Long current,
            @RequestParam(defaultValue = "10") Long size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String triggerType,
            @RequestParam(required = false) Integer enabled,
            @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(automationRuleService.page(requesterId, current, size, keyword, triggerType, enabled));
    }

    @Operation(summary = "新增规则")
    @PostMapping
    public R<Map<String, Object>> create(@RequestBody Map<String, Object> params,
                                          @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(automationRuleService.create(requesterId, params));
    }

    @Operation(summary = "修改规则")
    @PutMapping("/{ruleId}")
    public R<Map<String, Object>> update(@Parameter(description = "规则ID") @PathVariable Long ruleId,
                                          @RequestBody Map<String, Object> params,
                                          @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(automationRuleService.update(requesterId, ruleId, params));
    }

    @Operation(summary = "删除规则")
    @DeleteMapping("/{ruleId}")
    public R<Void> delete(@Parameter(description = "规则ID") @PathVariable Long ruleId,
                           @RequestHeader("X-User-Id") Long requesterId) {
        automationRuleService.delete(requesterId, ruleId);
        return R.ok();
    }

    @Operation(summary = "启用 / 停用规则")
    @PutMapping("/{ruleId}/enabled")
    public R<Map<String, Object>> toggle(@Parameter(description = "规则ID") @PathVariable Long ruleId,
                                          @RequestParam boolean enabled,
                                          @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(automationRuleService.toggle(requesterId, ruleId, enabled));
    }

    @Operation(summary = "立即执行一次规则")
    @PostMapping("/{ruleId}/run")
    public R<Map<String, Object>> run(@Parameter(description = "规则ID") @PathVariable Long ruleId,
                                       @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(automationRuleService.run(requesterId, ruleId));
    }

    @Operation(summary = "规则执行日志")
    @GetMapping("/{ruleId}/logs")
    public R<List<Map<String, Object>>> logs(@Parameter(description = "规则ID") @PathVariable Long ruleId,
                                              @RequestParam(defaultValue = "50") Integer limit,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(automationRuleService.logs(requesterId, ruleId, limit));
    }
}
