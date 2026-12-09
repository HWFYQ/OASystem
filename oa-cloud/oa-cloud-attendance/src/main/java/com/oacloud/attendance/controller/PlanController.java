package com.oacloud.attendance.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.attendance.entity.PlanContent;
import com.oacloud.attendance.service.PlanService;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 工作计划 Controller
 * 路由前缀：/api/attendance/plan（同时保留 /api/plan 裸路径兼容）
 * 内部适配精简表 aoa_content(content_type='plan')
 * 网关：/api/attendance/plan/** -> /attendance/api/attendance/plan/**
 */
@Tag(name = "工作计划", description = "工作计划CRUD、计划评论")
@RestController
@RequestMapping({"/api/attendance/plan", "/api/plan"})
@RequiredArgsConstructor
@Validated
public class PlanController {

    private final PlanService planService;

    @Operation(summary = "分页查询工作计划列表")
    @GetMapping("/page")
    public R<PageResult<Map<String, Object>>> page(
            @Parameter(description = "当前页码") @RequestParam(defaultValue = "1") Long current,
            @Parameter(description = "每页大小") @RequestParam(defaultValue = "10") Long size,
            @Parameter(description = "创建用户ID") @RequestParam(required = false) Long userId,
            @Parameter(description = "部门ID") @RequestParam(required = false) Long deptId,
            @Parameter(description = "计划标题(模糊)") @RequestParam(required = false) String title,
            @Parameter(description = "计划类型key(日计划/周计划/月计划)") @RequestParam(required = false) String typeKey,
            @Parameter(description = "计划状态key") @RequestParam(required = false) String statusKey,
            @Parameter(description = "开始日期(yyyy-MM-dd)") @RequestParam(required = false) String startDate,
            @Parameter(description = "结束日期(yyyy-MM-dd)") @RequestParam(required = false) String endDate) {
        Page<PlanContent> page = new Page<>(current, size);
        return R.ok(planService.getPlanPage(page, userId, deptId, title, typeKey, statusKey, startDate, endDate));
    }

    @Operation(summary = "获取某用户的全部工作计划")
    @GetMapping("/user/{userId}")
    public R<List<Map<String, Object>>> getUserPlans(
            @Parameter(description = "用户ID") @PathVariable Long userId) {
        return R.ok(planService.getUserPlans(userId));
    }

    @Operation(summary = "根据ID获取工作计划详情")
    @GetMapping("/{id}")
    public R<Map<String, Object>> getById(@Parameter(description = "计划ID") @PathVariable Long id) {
        return R.ok(planService.getPlanById(id));
    }

    @Operation(summary = "新增工作计划")
    @PostMapping
    public R<Void> add(@RequestBody Map<String, Object> params) {
        return planService.addPlan(params) ? R.ok() : R.fail("新增工作计划失败");
    }

    @Operation(summary = "更新工作计划")
    @PutMapping
    public R<Void> update(@RequestBody Map<String, Object> params) {
        return planService.updatePlan(params) ? R.ok() : R.fail("更新工作计划失败");
    }

    @Operation(summary = "删除工作计划")
    @DeleteMapping("/{id}")
    public R<Void> delete(@Parameter(description = "计划ID") @PathVariable Long id) {
        return planService.deletePlan(id) ? R.ok() : R.fail("删除工作计划失败");
    }

    @Operation(summary = "追加工作计划评论/评价")
    @PostMapping("/{id}/comment")
    public R<Void> comment(@Parameter(description = "计划ID") @PathVariable Long id,
                           @RequestBody Map<String, String> body) {
        return planService.commentPlan(id, body.get("comment")) ? R.ok() : R.fail("评论失败");
    }
}
