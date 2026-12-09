package com.oacloud.system.controller;

import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.system.service.MeetingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 会议助手：预定、冲突检测、AI 纪要。
 *
 * 两条业务主线：
 *   1) 线下会议室预定 —— 要选会议室、查冲突，冲突检测在 findConflicts / conflictPairs；
 *   2) 线上会议 —— 不占会议室，创建时直接生成会议号，参会者用会议号入会。
 *
 * 所有接口都从 X-User-Id 头取当前用户，用于判定"我能不能改/取消这场会"。
 */
@Tag(name = "会议助手", description = "会议室预定冲突检测、AI 会议纪要")
@RestController
@RequestMapping("/api/system/meetings")
@RequiredArgsConstructor
@Validated
public class MeetingController {

    private final MeetingService meetingService;
    private final PermissionGuard permissionGuard;

    /** 创建会议预定：线下预约会先做冲突检测，线上会议（不选会议室）直接创建并生成会议号。 */
    @Operation(summary = "创建会议预定")
    @PostMapping
    public R<Map<String, Object>> create(@RequestBody Map<String, Object> params,
                                           @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(meetingService.createMeeting(requesterId, params));
    }

    /** 更新会议预定：改时间/会议室同样会重新校验冲突。 */
    @Operation(summary = "更新会议预定")
    @PutMapping("/{meetingId}")
    public R<Map<String, Object>> update(@Parameter(description = "会议ID") @PathVariable Long meetingId,
                                          @RequestBody Map<String, Object> params,
                                          @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(meetingService.updateMeeting(requesterId, meetingId, params));
    }

    /** 取消会议：把状态置为已取消，并释放占用的会议室时段。 */
    @Operation(summary = "取消会议")
    @DeleteMapping("/{meetingId}")
    public R<Void> cancel(@Parameter(description = "会议ID") @PathVariable Long meetingId,
                          @RequestHeader("X-User-Id") Long requesterId) {
        meetingService.cancelMeeting(requesterId, meetingId);
        return R.ok();
    }

    /** 会议详情：含参会人、会议室、会议号等信息。 */
    @Operation(summary = "会议详情")
    @GetMapping("/{meetingId}")
    public R<Map<String, Object>> detail(@Parameter(description = "会议ID") @PathVariable Long meetingId,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(meetingService.detail(requesterId, meetingId));
    }

    /**
     * 会议分页列表：支持按会议室、状态、关键词、日期区间、会议模式（OFFLINE/ONLINE）多维筛选，
     * 所有筛选条件都可为空，空则不过滤。
     */
    @Operation(summary = "会议列表分页")
    @GetMapping("/page")
    public R<PageResult<Map<String, Object>>> page(
            @RequestParam(defaultValue = "1") Long current,
            @RequestParam(defaultValue = "10") Long size,
            @RequestParam(required = false) Long roomId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false) String meetingMode,
            @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(meetingService.page(requesterId, current, size, roomId, status, keyword, startDate, endDate, meetingMode));
    }

    /**
     * 冲突检测：创建/修改会议前前端先调这个接口，
     * excludeMeetingId 用于修改场景——排除自己这场会，否则会跟自己冲突。
     */
    @Operation(summary = "冲突检测：查询指定会议室时间段内的冲突会议")
    @GetMapping("/conflicts")
    public R<List<Map<String, Object>>> conflicts(@RequestParam Long roomId,
                                                  @RequestParam String startTime,
                                                  @RequestParam String endTime,
                                                  @RequestParam(required = false) Long excludeMeetingId,
                                                  @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(meetingService.findConflicts(roomId, startTime, endTime, excludeMeetingId));
    }

    /** AI 生成会议纪要：rawText 是会议录音转写或手记原文，交给大模型整理成纪要。 */
    @Operation(summary = "AI 生成会议纪要")
    @PostMapping("/{meetingId}/generate-minutes")
    public R<Map<String, Object>> generateMinutes(@Parameter(description = "会议ID") @PathVariable Long meetingId,
                                                    @RequestBody(required = false) Map<String, Object> params,
                                                    @RequestHeader("X-User-Id") Long requesterId) {
        String rawText = params == null ? null : (params.get("rawText") == null ? null : params.get("rawText").toString());
        return R.ok(meetingService.generateMinutes(requesterId, meetingId, rawText));
    }

    /** 会议室时间轴：返回某天全部会议室及其会议排布，供管理端甘特图渲染；date 为空默认取今天。 */
    @Operation(summary = "会议室时间轴：某天全部会议室与会议（会议管理总览的甘特图数据）")
    @GetMapping("/timeline")
    public R<Map<String, Object>> timeline(@RequestParam(required = false) String date,
                                            @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(meetingService.timeline(date, requesterId));
    }

    /** 冲突会议对：某天里同一会议室互相重叠的所有会议组合，供管理端做冲突治理。 */
    @Operation(summary = "某天同会议室互相重叠的会议对")
    @GetMapping("/conflict-pairs")
    public R<List<Map<String, Object>>> conflictPairs(@RequestParam(required = false) String date,
                                                       @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(meetingService.conflictPairs(date, requesterId));
    }

    /** 我的线上会议：我是主持人或被邀请的线上会议，返回里带会议号方便入会。 */
    @Operation(summary = "我受邀/我主持的线上会议列表（含会议号）")
    @GetMapping("/live/invites")
    public R<List<Map<String, Object>>> myInvites(@RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(meetingService.myInvites(requesterId));
    }

    /** 按会议号入会：解析会议号对应的会议，同时判定当前用户是主持人还是普通参会者。 */
    @Operation(summary = "按会议号解析线上会议（加入时判定主持人身份与起止时间）")
    @GetMapping("/live/resolve")
    public R<Map<String, Object>> resolve(@RequestParam String no,
                                          @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(meetingService.resolveByNo(no, requesterId));
    }

    /** 未读邀请数：只返回一个整数，前端侧栏用它渲染红色徽标。 */
    @Operation(summary = "我未读的线上会议邀请数（侧栏「线上参会」红色徽标）")
    @GetMapping("/live/invite-count")
    public R<Integer> inviteUnreadCount(@RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(meetingService.inviteUnreadCount(requesterId));
    }

    /** 未结束的线上会议数：给「会议管理」父菜单和「线上会议」页签渲染角标。 */
    @Operation(summary = "我未结束的线上会议数（会议管理父菜单、线上会议页签角标）")
    @GetMapping("/live/active-count")
    public R<Integer> activeLiveCount(@RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(meetingService.activeLiveCount(requesterId));
    }

    /** 标记已读：用户点开某场会议邀请后，清掉它的未读标记。 */
    @Operation(summary = "标记线上会议邀请为已读")
    @PostMapping("/{meetingId}/invite/read")
    public R<Void> readInvite(@Parameter(description = "会议ID") @PathVariable Long meetingId,
                              @RequestHeader("X-User-Id") Long requesterId) {
        meetingService.readInvite(requesterId, meetingId);
        return R.ok();
    }

    /** 管理员台账：需要 meeting:live:read 权限，权限校验在 Service 里做。 */
    @Operation(summary = "管理员治理：全部线上会议台账（只读，需 meeting:live:read）")
    @GetMapping("/live/admin/page")
    public R<PageResult<Map<String, Object>>> adminLivePage(
            @RequestParam(defaultValue = "1") Long current,
            @RequestParam(defaultValue = "10") Long size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status,
            @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(meetingService.adminLivePage(requesterId, current, size, keyword, status));
    }

    /**
     * 强制结束会议：管理员把 end_time 改成当前时间，
     * 前端各端轮询到结束时间已过就自动离场——不需要真的推送消息。
     */
    @Operation(summary = "管理员治理：强制结束会议（把结束时间提前到现在，各端自动离场，需 meeting:live:manage）")
    @PostMapping("/{meetingId}/live/end-now")
    public R<Void> endNow(@Parameter(description = "会议ID") @PathVariable Long meetingId,
                          @RequestHeader("X-User-Id") Long requesterId) {
        meetingService.endMeetingNow(requesterId, meetingId);
        return R.ok();
    }

    /** 进行中/即将开始：首页卡片用，按时间窗口筛出正在进行和马上要开的会。 */
    @Operation(summary = "正在进行与即将开始的会议")
    @GetMapping("/upcoming")
    public R<List<Map<String, Object>>> upcoming(@RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(meetingService.upcoming(requesterId));
    }
}