package com.oacloud.attendance.controller;

import com.alibaba.fastjson2.JSON;
import com.oacloud.attendance.service.AttendService;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Tag(name = "人事专员考勤管理", description = "打卡记录与统计管理")
@RestController
@RequestMapping("/api/attendance/manage")
@RequiredArgsConstructor
public class AttendManageController {

    private final AttendService attendService;

    @Operation(summary = "打卡记录分页")
    @GetMapping("/records/page")
    public R<PageResult<Map<String, Object>>> recordPage(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "20") long size,
            @RequestParam(required = false) Long deptId,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) String userName,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false) String amStatus,
            @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(attendService.recordPage(current, size, deptId, userId, userName, startDate, endDate, amStatus, requesterId));
    }

    @Operation(summary = "新增打卡记录")
    @PostMapping("/records")
    public R<Map<String, Object>> createRecord(@RequestBody Map<String, Object> payload,
                                               @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(attendService.createRecord(payload, requesterId));
    }

    @Operation(summary = "编辑打卡记录")
    @PutMapping("/records/{id}")
    public R<Map<String, Object>> updateRecord(@PathVariable Long id,
                                               @RequestBody Map<String, Object> payload,
                                               @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(attendService.updateRecord(id, payload, requesterId));
    }

    @Operation(summary = "删除打卡记录")
    @DeleteMapping("/records/{id}")
    public R<Void> deleteRecord(@PathVariable Long id, @RequestHeader("X-User-Id") Long requesterId) {
        attendService.deleteRecord(id, requesterId);
        return R.ok();
    }

    @Operation(summary = "批量删除打卡记录")
    @PostMapping("/records/batch-delete")
    public R<Void> batchDeleteRecords(@RequestBody List<Long> ids,
                                      @RequestHeader("X-User-Id") Long requesterId) {
        attendService.batchDeleteRecords(ids, requesterId);
        return R.ok();
    }

    @Operation(summary = "导出打卡记录")
    @GetMapping("/records/export")
    public void exportRecords(@RequestParam(required = false) Long deptId,
                              @RequestParam(required = false) Long userId,
                              @RequestParam(required = false) String userName,
                              @RequestParam(required = false) String startDate,
                              @RequestParam(required = false) String endDate,
                              @RequestParam(required = false) String amStatus,
                              @RequestHeader("X-User-Id") Long requesterId,
                              HttpServletResponse response) throws IOException {
        byte[] data = attendService.exportRecords(deptId, userId, userName, startDate, endDate, amStatus, requesterId);
        String fileName = "打卡记录-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")) + ".csv";
        response.setContentType("text/csv;charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" + URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20"));
        response.setContentLength(data.length);
        response.getOutputStream().write(data);
    }

    @Operation(summary = "导入外部考勤数据")
    @PostMapping("/records/import")
    public R<Map<String, Object>> importRecords(@RequestParam("file") MultipartFile file,
                                                @RequestHeader("X-User-Id") Long requesterId) throws IOException {
        List<Map<String, Object>> rows = parseImportCsv(file);
        int count = attendService.importRecords(rows, requesterId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("imported", count);
        result.put("total", rows.size());
        return R.ok(result);
    }

    @Operation(summary = "打卡统计概览")
    @GetMapping("/statistics/overview")
    public R<Map<String, Object>> statisticsOverview(
            @RequestParam(required = false) Long deptId,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(attendService.statisticsOverview(deptId, userId, startDate, endDate, requesterId));
    }

    @Operation(summary = "打卡统计分页")
    @GetMapping("/statistics/page")
    public R<PageResult<Map<String, Object>>> statisticsPage(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "20") long size,
            @RequestParam(required = false) Long deptId,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) String userName,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false, defaultValue = "false") Boolean onlyAbnormal,
            @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(attendService.statisticsPage(current, size, deptId, userId, userName, startDate, endDate, onlyAbnormal, requesterId));
    }

    @Operation(summary = "导出打卡统计")
    @GetMapping("/statistics/export")
    public void exportStatistics(@RequestParam(required = false) Long deptId,
                                 @RequestParam(required = false) Long userId,
                                 @RequestParam(required = false) String userName,
                                 @RequestParam(required = false) String startDate,
                                 @RequestParam(required = false) String endDate,
                                 @RequestParam(required = false, defaultValue = "false") Boolean onlyAbnormal,
                                 @RequestHeader("X-User-Id") Long requesterId,
                                 HttpServletResponse response) throws IOException {
        byte[] data = attendService.exportStatistics(deptId, userId, userName, startDate, endDate, onlyAbnormal, requesterId);
        String fileName = "打卡统计-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")) + ".csv";
        response.setContentType("text/csv;charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" + URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20"));
        response.setContentLength(data.length);
        response.getOutputStream().write(data);
    }

    @Operation(summary = "个人考勤明细")
    @GetMapping("/statistics/detail")
    public R<List<Map<String, Object>>> statisticsDetail(
            @RequestParam Long userId,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(attendService.statisticsDetail(userId, startDate, endDate, requesterId));
    }

    // ==================== 定位未校验核验（人事专员核验，系统管理员只读） ====================

    @Operation(summary = "定位未校验核验单分页")
    @GetMapping("/verify/page")
    public R<PageResult<Map<String, Object>>> verifyPage(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "20") long size,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) String userName,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false) String status,
            @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(attendService.verifyPage(current, size, userId, userName, startDate, endDate, status, requesterId));
    }

    @Operation(summary = "定位未校验核验概览")
    @GetMapping("/verify/stats")
    public R<Map<String, Object>> verifyStats(@RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(attendService.verifyStats(requesterId));
    }

    @Operation(summary = "人事专员核验：通过则打卡有效，不通过则计缺卡并通知本人补卡")
    @PostMapping("/verify/handle")
    public R<Map<String, Object>> verifyHandle(@RequestBody Map<String, Object> payload,
                                               @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(attendService.verifyHandle(payload, requesterId));
    }

    private List<Map<String, Object>> parseImportCsv(MultipartFile file) throws IOException {
        String text = new String(file.getBytes(), StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        String[] lines = text.split("\r?\n");
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            String[] cells = line.split(",(?=(?:[^\"]*\"[^\"]*\")*[^\"]*$)", -1);
            for (int j = 0; j < cells.length; j++) cells[j] = cells[j].replaceAll("^\"|\"$", "").replace("\"\"", "\"");
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("userName", cells.length > 0 ? cells[0] : null);
            row.put("realName", cells.length > 1 ? cells[1] : null);
            row.put("attendDate", cells.length > 2 ? cells[2] : null);
            row.put("amTime", cells.length > 3 ? cells[3] : null);
            row.put("pmTime", cells.length > 4 ? cells[4] : null);
            rows.add(row);
        }
        return rows;
    }
}
