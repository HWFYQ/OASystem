package com.oacloud.system.controller;

import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import com.oacloud.system.service.MeetingRoomService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

@Tag(name = "会议室信息")
@RestController
@RequestMapping("/api/system/meeting-rooms")
@RequiredArgsConstructor
public class MeetingRoomController {

    private final MeetingRoomService meetingRoomService;

    @Operation(summary = "全部可用会议室（供流程下拉）")
    @GetMapping("/list")
    public R<List<Map<String, Object>>> list(@RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(meetingRoomService.list(requesterId));
    }

    @Operation(summary = "分页查询会议室")
    @GetMapping("/page")
    public R<PageResult<Map<String, Object>>> page(@RequestParam(defaultValue = "1") long current,
                                                     @RequestParam(defaultValue = "20") long size,
                                                     @RequestParam(required = false) String roomName,
                                                     @RequestParam(required = false) String roomType,
                                                     @RequestParam(required = false) String availableStatus,
                                                     @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(meetingRoomService.page(current, size, roomName, roomType, availableStatus, requesterId));
    }

    @Operation(summary = "新增会议室")
    @PostMapping
    public R<Map<String, Object>> create(@RequestBody Map<String, Object> payload,
                                           @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(meetingRoomService.create(payload, requesterId));
    }

    @Operation(summary = "编辑会议室")
    @PutMapping("/{id}")
    public R<Map<String, Object>> update(@PathVariable Long id,
                                           @RequestBody Map<String, Object> payload,
                                           @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(meetingRoomService.update(id, payload, requesterId));
    }

    @Operation(summary = "删除会议室")
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id, @RequestHeader("X-User-Id") Long requesterId) {
        meetingRoomService.delete(id, requesterId);
        return R.ok();
    }

    @Operation(summary = "批量删除会议室")
    @PostMapping("/batch-delete")
    public R<Void> batchDelete(@RequestBody List<Long> ids, @RequestHeader("X-User-Id") Long requesterId) {
        meetingRoomService.batchDelete(ids, requesterId);
        return R.ok();
    }

    @Operation(summary = "导出会议室")
    @GetMapping("/export")
    public void export(@RequestParam(required = false) String roomName,
                       @RequestParam(required = false) String roomType,
                       @RequestParam(required = false) String availableStatus,
                       @RequestHeader("X-User-Id") Long requesterId,
                       HttpServletResponse response) throws IOException {
        byte[] content = meetingRoomService.export(roomName, roomType, availableStatus, requesterId);
        String name = "会议室信息-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")) + ".csv";
        response.setContentType("text/csv;charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" + URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20"));
        response.setContentLength(content.length);
        response.getOutputStream().write(content);
    }

    @Operation(summary = "会议室设备台账")
    @GetMapping("/{id}/devices")
    public R<List<Map<String, Object>>> listDevices(@Parameter(description = "会议室ID") @PathVariable Long id,
                                                      @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(meetingRoomService.listDevices(id, requesterId));
    }

    @Operation(summary = "保存会议室设备台账（整份覆盖）")
    @PutMapping("/{id}/devices")
    public R<List<Map<String, Object>>> saveDevices(@Parameter(description = "会议室ID") @PathVariable Long id,
                                                     @RequestBody List<Map<String, Object>> devices,
                                                     @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(meetingRoomService.saveDevices(id, devices, requesterId));
    }

    @Operation(summary = "设备就绪状态汇总（按设备类型）")
    @GetMapping("/devices")
    public R<List<Map<String, Object>>> deviceSummary(@RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(meetingRoomService.deviceSummary(requesterId));
    }
}
