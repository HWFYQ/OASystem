package com.oacloud.attendance.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.attendance.entity.Attend;
import com.oacloud.attendance.entity.AttendanceSetting;
import com.oacloud.attendance.dto.AttendanceAdminOverview;
import com.oacloud.attendance.service.AttendService;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 考勤打卡 Controller - 保持前端契约不变
 * 路由前缀：/api/attend
 */
@Tag(name = "考勤打卡管理", description = "上下班打卡、考勤查询、月考勤统计")
@RestController
@RequestMapping({"/api/attend", "/api/attendance/attend"})
@RequiredArgsConstructor
@Validated
public class AttendController {

    private final AttendService attendService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "打卡考勤")
    @PostMapping
    public R<Map<String, Object>> attend(@RequestBody Map<String, Object> params,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        params.put("userId", requesterId);
        return R.ok(attendService.attend(params));
    }

    @Operation(summary = "分页查询考勤记录")
    @GetMapping("/page")
    public R<PageResult<Map<String, Object>>> page(
            @Parameter(description = "当前页码") @RequestParam(defaultValue = "1") Long current,
            @Parameter(description = "每页大小") @RequestParam(defaultValue = "10") Long size,
            @Parameter(description = "用户ID") @RequestParam(required = false) Long userId,
            @Parameter(description = "考勤日期(yyyy-MM-dd)，精确匹配某一天") @RequestParam(required = false) String attendDate,
            @Parameter(description = "开始日期(yyyy-MM-dd)") @RequestParam(required = false) String startDate,
            @Parameter(description = "结束日期(yyyy-MM-dd)") @RequestParam(required = false) String endDate,
            @Parameter(description = "考勤状态：10正常 11迟到 12早退 13缺卡 14旷工") @RequestParam(required = false) Integer statusKey) {
        Page<Attend> page = new Page<>(current, size);
        return R.ok(attendService.getAttendPage(page, userId, attendDate, startDate, endDate, statusKey));
    }

    @Operation(summary = "获取用户某月考勤记录")
    @GetMapping("/month")
    public R<List<Map<String, Object>>> getMonthAttends(
            @Parameter(description = "用户ID") @RequestParam Long userId,
            @Parameter(description = "年份") @RequestParam Integer year,
            @Parameter(description = "月份") @RequestParam Integer month) {
        return R.ok(attendService.getMonthAttends(userId, year, month));
    }

    @Operation(summary = "获取用户某月考勤统计")
    @GetMapping("/month/stats")
    public R<Map<String, Object>> getMonthAttendStats(
            @Parameter(description = "用户ID") @RequestParam Long userId,
            @Parameter(description = "年份") @RequestParam Integer year,
            @Parameter(description = "月份") @RequestParam Integer month) {
        return R.ok(attendService.getMonthAttendStats(userId, year, month));
    }

    @Operation(summary = "获取上下班时间配置")
    @GetMapping("/setting")
    public R<AttendanceSetting> getSetting() {
        return R.ok(attendService.getAttendanceSetting());
    }

    @Operation(summary = "系统管理员更新上下班时间配置")
    @PutMapping("/setting")
    public R<AttendanceSetting> updateSetting(
            @RequestBody Map<String, Object> params,
            @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(attendService.updateAttendanceSetting(params, requesterId));
    }

    @Operation(summary = "系统管理员考勤概览")
    @GetMapping("/setting/overview")
    public R<AttendanceAdminOverview> settingOverview(
            @RequestParam(defaultValue = "7") Integer days,
            @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(attendService.getAttendanceAdminOverview(days, requesterId));
    }

    @Operation(summary = "管理员扫描指定日期的旷工（工作日上下班均未打卡记为旷工）")
    @PostMapping("/absent/scan")
    public R<Map<String, Object>> scanAbsent(
            @Parameter(description = "扫描日期(yyyy-MM-dd)，默认今天") @RequestParam(required = false) String date,
            @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:attendance:setting");
        LocalDate target = parseDateOrDefault(date);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("date", target.toString());
        result.put("absentUsers", attendService.scanAbsent(target));
        return R.ok(result);
    }

    @Operation(summary = "管理员立即执行旷工预警检查（达到阈值向人事专员下发通知）")
    @PostMapping("/absent/warnings/check")
    public R<List<Map<String, Object>>> checkAbsentWarnings(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:attendance:setting");
        return R.ok(attendService.checkAbsentWarnings());
    }

    @Operation(summary = "查询旷工预警列表")
    @GetMapping("/absent/warnings")
    public R<List<Map<String, Object>>> absentWarnings(
            @Parameter(description = "查询最近天数") @RequestParam(defaultValue = "30") Integer days,
            @RequestHeader("X-User-Id") Long requesterId) {
        if (!permissionGuard.hasPermission(requesterId, "system:attendance:setting")
                && !permissionGuard.hasPermission(requesterId, "attendance:statistics:read")) {
            throw new BusinessException("无权查看考勤旷工预警");
        }
        return R.ok(attendService.listAbsentWarnings(days == null ? 30 : days));
    }

    private LocalDate parseDateOrDefault(String date) {
        if (date == null || date.isBlank()) return LocalDate.now();
        try {
            return LocalDate.parse(date.trim());
        } catch (Exception exception) {
            throw new BusinessException("日期格式必须为 yyyy-MM-dd");
        }
    }

    @Operation(summary = "根据ID获取考勤详情")
    @GetMapping("/{id}")
    public R<Attend> getById(@Parameter(description = "考勤ID") @PathVariable Long id) {
        return R.ok(attendService.getAttendById(id));
    }

    @Operation(summary = "更新考勤记录")
    @PutMapping
    public R<Void> update(@RequestBody Attend attend) {
        return attendService.updateAttend(attend) ? R.ok() : R.fail("更新考勤失败");
    }

    @Operation(summary = "删除考勤记录")
    @DeleteMapping("/{id}")
    public R<Void> delete(@Parameter(description = "考勤ID") @PathVariable Long id) {
        return attendService.deleteAttend(id) ? R.ok() : R.fail("删除考勤失败");
    }
}
