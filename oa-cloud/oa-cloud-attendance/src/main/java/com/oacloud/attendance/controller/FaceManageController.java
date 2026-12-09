package com.oacloud.attendance.controller;

import com.oacloud.attendance.service.FaceManageService;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 人脸管理 Controller（人事经理 / 人事专员使用，系统管理员兜底）
 * 路由：/api/attendance/face/manage
 *
 * <p>这里只做"看"与"催"、"重置"、"删除"三件事：
 * 管理人绝不代员工采集人脸，采集入口仍然只有员工自己的考勤打卡页。</p>
 */
@Tag(name = "人脸管理", description = "人脸底库名单、校验流水、催录与重置删除")
@RestController
@RequestMapping("/api/attendance/face/manage")
@RequiredArgsConstructor
public class FaceManageController {

    private final FaceManageService faceManageService;

    @Operation(summary = "人脸底库概览：覆盖率、今日校验情况、当前生效规则")
    @GetMapping("/summary")
    public R<Map<String, Object>> summary(@RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(faceManageService.summary(requesterId));
    }

    @Operation(summary = "人脸底库名单分页")
    @GetMapping("/list")
    public R<PageResult<Map<String, Object>>> list(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "20") long size,
            @RequestParam(required = false) Long deptId,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) String userName,
            @RequestParam(required = false) String status,
            @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(faceManageService.list(current, size, deptId, userId, userName, status, requesterId));
    }

    @Operation(summary = "人脸校验流水分页（默认最近七天）")
    @GetMapping("/logs")
    public R<PageResult<Map<String, Object>>> logs(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "20") long size,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) String userName,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false) String result,
            @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(faceManageService.logs(current, size, userId, userName,
                parseDate(startDate), parseDate(endDate), result, requesterId));
    }

    @Operation(summary = "发送录脸催办通知（不指定人则催全部未录入/需重录的员工）")
    @PostMapping("/remind")
    public R<Map<String, Object>> remind(@RequestBody(required = false) Map<String, Object> payload,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(faceManageService.remind(parseIds(payload), text(payload, "note"), requesterId));
    }

    @Operation(summary = "重置人脸底库：置为停用，员工下次打卡前必须重新录入")
    @PostMapping("/reset")
    public R<Map<String, Object>> reset(@RequestBody(required = false) Map<String, Object> payload,
                                        @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(faceManageService.reset(parseIds(payload), requesterId));
    }

    @Operation(summary = "删除人脸底库（员工要求删除个人信息时）")
    @PostMapping("/remove")
    public R<Map<String, Object>> remove(@RequestBody(required = false) Map<String, Object> payload,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(faceManageService.remove(parseIds(payload), requesterId));
    }

    /** 兼容两种写法：{userIds:[1,2]} 与直接提交 [1,2] */
    private List<Long> parseIds(Map<String, Object> payload) {
        if (payload == null) return List.of();
        Object raw = payload.get("userIds") != null ? payload.get("userIds") : payload.get("ids");
        if (!(raw instanceof List<?> list)) return List.of();
        List<Long> ids = new ArrayList<>();
        for (Object item : list) {
            if (item == null) continue;
            try {
                ids.add(Long.valueOf(String.valueOf(item)));
            } catch (NumberFormatException ignored) {
                // 非法 ID 直接跳过，不让一条脏数据挡住整批操作
            }
        }
        return ids;
    }

    private String text(Map<String, Object> payload, String key) {
        if (payload == null || payload.get(key) == null) return null;
        return String.valueOf(payload.get(key));
    }

    private LocalDate parseDate(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeParseException exception) {
            return null;
        }
    }
}
