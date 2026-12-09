package com.oacloud.notice.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.notice.service.NoticeService;
import com.oacloud.notice.service.NoticeViewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 通知公告管理 Controller（精简表适配版）
 * 路由前缀 /api/notice - **保持完全不变**
 *
 * 原 aoa_notice_list + aoa_notice_user_relation 两张表改为：
 *  - aoa_content  content_type='notice' 存储通知主体
 *  - aoa_rel      rel_type='NOTICE_USER' 存储通知用户关联(read_flag=已读标记)
 */
// @Tag：Swagger 接口分组标签
@Tag(name = "通知公告管理", description = "通知CRUD、通知列表、标记已读、未读数统计")
// @RestController：返回 JSON；@RequestMapping：统一路径前缀
@RestController
@RequestMapping("/api/notice")
// @RequiredArgsConstructor：为 final 字段生成构造器注入
@RequiredArgsConstructor
// @Validated：开启方法级参数校验
@Validated
public class NoticeController {

    /** 通知业务接口（发布/更新/删除/已读） */
    private final NoticeService noticeService;

    /** 通知视图服务（列表/详情展示字段的组装） */
    private final NoticeViewService noticeViewService;

    /** 权限守卫：发布/编辑/删除前校验 notice:publish 权限 */
    private final PermissionGuard permissionGuard;

    @Operation(summary = "分页查询通知列表")
    @GetMapping("/page")
    public R<PageResult<Map<String, Object>>> page(@RequestParam(defaultValue = "1") Long current,
                                                   @RequestParam(defaultValue = "10") Long size,
                                                   @RequestParam(required = false) String title,
                                                   @RequestParam(required = false) Long typeId,
                                                   @RequestParam(required = false) Long statusId,
                                                   @RequestParam(required = false) String startDate,
                                                   @RequestParam(required = false) String endDate,
                                                   @RequestParam(required = false) Long userId,
                                                   @RequestParam(defaultValue = "false") boolean plainTimeSort,
                                                   @RequestHeader("X-User-Id") Long requesterId) {
        // 可见范围、已读、类型/状态名称与颜色、发布人、附件全部由后端组装
        boolean canPublish = permissionGuard.hasPermission(requesterId, "notice:publish");
        Long viewerId = userId != null ? userId : requesterId;
        IPage<Map<String, Object>> page = noticeViewService.listNotices(
                current, size, viewerId, title, typeId, statusId, startDate, endDate, canPublish, plainTimeSort);
        PageResult<Map<String, Object>> result = PageResult.of(page.getRecords(), page.getTotal(),
                page.getCurrent(), page.getSize());
        return R.ok(result);
    }

    @Operation(summary = "公告字典（类型/状态，取 aoa_dict）")
    @GetMapping("/dict/{model}")
    public R<List<Map<String, Object>>> dict(@PathVariable String model) {
        return R.ok(noticeViewService.getDict(model));
    }

    @Operation(summary = "根据ID获取通知详情")
    @GetMapping("/{id}")
    public R<Map<String, Object>> getById(@PathVariable Long id,
                                          @RequestParam(required = false) Long userId,
                                          @RequestHeader("X-User-Id") Long requesterId) {
        // 详情字段（发布人、范围、附件、已读）由后端组装
        Map<String, Object> detail = noticeViewService.getDetail(id, userId != null ? userId : requesterId);
        if (detail == null) return R.fail("通知不存在");
        return R.ok(detail);
    }

    /**
     * 发布通知：先校验 notice:publish 权限，发布人强制取请求头身份
     */
    @Operation(summary = "发布通知")
    @PostMapping({"", "/", "/create"})
    public R<Void> add(@RequestBody Map<String, Object> params,
                       @RequestHeader("X-User-Id") Long requesterId) {
        // 权限不足直接抛业务异常，中断发布
        permissionGuard.require(requesterId, "notice:publish");
        params.put("userId", requesterId);
        List<Long> targetUserIds = toLongList(params.get("targetUserIds"));
        return noticeService.publishNotice(params, targetUserIds) ? R.ok() : R.fail("发布通知失败");
    }

    /**
     * 系统内部定向通知：供流程催办、告警等业务消息调用。
     * 不做 notice:publish 权限校验（催办发起人是普通员工），但强制 content_type='notice'，
     * 并且只发给显式指定的 targetUserIds，避免误发全员公告。
     */
    @Operation(summary = "系统内部定向通知（催办/告警）")
    @PostMapping("/internal/publish")
    public R<Void> publishSystemNotice(@RequestBody Map<String, Object> params,
                                       @RequestHeader("X-User-Id") Long requesterId) {
        params.put("contentType", "notice");
        params.put("userId", requesterId);
        List<Long> targetUserIds = toLongList(params.get("targetUserIds"));
        if (targetUserIds.isEmpty()) return R.fail("系统通知必须指定收件人");
        return noticeService.publishNotice(params, targetUserIds) ? R.ok() : R.fail("系统通知发布失败");
    }

    @Operation(summary = "更新通知")
    @PutMapping({"", "/", "/update"})
    public R<Void> update(@RequestBody Map<String, Object> params,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "notice:publish");
        return noticeService.updateNotice(params, requesterId) ? R.ok() : R.fail("只能编辑自己发布的公告");
    }

    @Operation(summary = "删除通知")
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id, @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "notice:publish");
        return noticeService.removeNotice(id, requesterId) ? R.ok() : R.fail("只能删除自己发布的公告");
    }

    @Operation(summary = "通知列表（按当前用户）")
    @GetMapping("/list")
    public R<List<Map<String, Object>>> getNoticeList(@RequestParam(required = false) Long userId,
                                                      @RequestParam(required = false) Long type,
                                                      @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(noticeService.getNoticeListForUser(requesterId, type));
    }

    @Operation(summary = "标记已读")
    @PutMapping("/{id}/read")
    public R<Void> markAsRead(@PathVariable Long id, @RequestParam(required = false) Long userId,
                              @RequestHeader("X-User-Id") Long requesterId) {
        return noticeService.markAsRead(id, requesterId) ? R.ok() : R.fail("标记已读失败");
    }

    @Operation(summary = "标记全部已读")
    @PutMapping("/readAll")
    public R<Void> markAllAsRead(@RequestParam(required = false) Long userId,
                                 @RequestHeader("X-User-Id") Long requesterId) {
        return noticeService.markAllAsRead(requesterId) ? R.ok() : R.fail("标记全部已读失败");
    }

    @Operation(summary = "未读数统计")
    @GetMapping("/unreadCount")
    public R<Long> getUnreadCount(@RequestParam(required = false) Long userId,
                                  @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(noticeService.getUnreadCount(requesterId));
    }

    /** Object -> List<Long>：目标用户ID列表安全转换，非法项跳过不中断发布 */
    private List<Long> toLongList(Object value) {
        List<Long> ids = new ArrayList<>();
        if (!(value instanceof Iterable<?>)) return ids;
        for (Object item : (Iterable<?>) value) {
            if (item == null) continue;
            try {
                ids.add(Long.valueOf(item.toString()));
            } catch (NumberFormatException ignored) {
                // Ignore invalid values instead of failing the whole publication.
            }
        }
        return ids;
    }
}
