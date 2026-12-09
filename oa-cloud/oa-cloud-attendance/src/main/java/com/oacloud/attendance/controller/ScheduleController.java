package com.oacloud.attendance.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.attendance.entity.ScheduleContent;
import com.oacloud.attendance.service.ScheduleService;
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
 * 日程管理 Controller - 保持前端契约不变
 * 路由前缀：/api/schedule
 * 内部适配 aoa_content(schedule) + aoa_rel(SCHEDULE_USER)
 */
@Tag(name = "日程管理", description = "日程CRUD、人员日程查询")
@RestController
@RequestMapping({"/api/schedule", "/api/attendance/schedule"})
@RequiredArgsConstructor
@Validated
public class ScheduleController {

    private final ScheduleService scheduleService;

    @Operation(summary = "分页查询日程列表")
    @GetMapping("/page")
    public R<PageResult<Map<String, Object>>> page(
            @Parameter(description = "当前页码") @RequestParam(defaultValue = "1") Long current,
            @Parameter(description = "每页大小") @RequestParam(defaultValue = "10") Long size,
            @Parameter(description = "创建用户ID") @RequestParam(required = false) Long userId,
            @Parameter(description = "部门ID") @RequestParam(required = false) Long deptId,
            @Parameter(description = "日程标题(模糊)") @RequestParam(required = false) String title,
            @Parameter(description = "开始日期(yyyy-MM-dd)") @RequestParam(required = false) String startDate,
            @Parameter(description = "结束日期(yyyy-MM-dd)") @RequestParam(required = false) String endDate) {
        Page<ScheduleContent> page = new Page<>(current, size);
        return R.ok(scheduleService.getSchedulePage(page, userId, deptId, title, startDate, endDate));
    }

    @Operation(summary = "获取某用户的所有日程")
    @GetMapping("/user/{userId}")
    public R<List<Map<String, Object>>> getUserSchedules(
            @Parameter(description = "用户ID") @PathVariable Long userId) {
        return R.ok(scheduleService.getUserSchedules(userId));
    }

    @Operation(summary = "根据ID获取日程详情")
    @GetMapping("/{id}")
    public R<Map<String, Object>> getById(@Parameter(description = "日程ID") @PathVariable Long id) {
        return R.ok(scheduleService.getScheduleById(id));
    }

    @Operation(summary = "新增日程")
    @PostMapping
    public R<Void> add(@RequestBody Map<String, Object> params) {
        List<Long> userIds = toLongList(params.get("userIds"));
        return scheduleService.addSchedule(params, userIds) ? R.ok() : R.fail("新增日程失败");
    }

    @Operation(summary = "更新日程")
    @PutMapping
    public R<Void> update(@RequestBody Map<String, Object> params) {
        List<Long> userIds = toLongList(params.get("userIds"));
        return scheduleService.updateSchedule(params, userIds) ? R.ok() : R.fail("更新日程失败");
    }

    @Operation(summary = "删除日程")
    @DeleteMapping("/{id}")
    public R<Void> delete(@Parameter(description = "日程ID") @PathVariable Long id) {
        return scheduleService.deleteSchedule(id) ? R.ok() : R.fail("删除日程失败");
    }

    @Operation(summary = "获取日程参与人员")
    @GetMapping("/{id}/users")
    public R<List<Map<String, Object>>> getScheduleUsers(
            @Parameter(description = "日程ID") @PathVariable Long id) {
        return R.ok(scheduleService.getScheduleUsers(id));
    }

    private List<Long> toLongList(Object value) {
        if (!(value instanceof List<?> values)) return new java.util.ArrayList<>();
        List<Long> result = new java.util.ArrayList<>();
        for (Object item : values) {
            if (item == null) continue;
            try { result.add(Long.valueOf(item.toString())); }
            catch (NumberFormatException ignored) { }
        }
        return result;
    }
}
