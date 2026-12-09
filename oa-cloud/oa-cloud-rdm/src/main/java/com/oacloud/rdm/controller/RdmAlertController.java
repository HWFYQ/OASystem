package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmAlertService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 经营预警。
 *
 * <p>定时任务每天 08:30 自动生成，这里是人工触发入口与处理界面。
 * 生成接口与定时任务同源，所以"手动生成"和"自动跑"得到的结论一定一致。</p>
 */
@Tag(name = "经营预警", description = "未建应收 / 逾期 / 超预算 / 待付 / 质保到期")
@RestController
@RequestMapping("/api/rdm/alert")
@RequiredArgsConstructor
public class RdmAlertController {

    private final RdmAlertService alertService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "立即生成今日预警（与定时任务同源）")
    @PostMapping("/generate")
    public R<Map<String, Object>> generate(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:alert:generate");
        Map<String, Object> data = alertService.generate(requesterId);
        /* 生成和推送分开两次调用，HTTP 不能进生成事务（见 RdmAlertService.pushDaily 注释） */
        data.put("push", alertService.pushDaily());
        return R.ok(data);
    }

    @Operation(summary = "手动推送今日预警（配好 webhook 后先在这里试）")
    @PostMapping("/push")
    public R<Map<String, Object>> push(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:alert:generate");
        return R.ok(alertService.pushDaily());
    }

    @Operation(summary = "我的预警")
    @GetMapping("/my")
    public R<List<Map<String, Object>>> my(@RequestParam(required = false) String status,
                                           @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:alert:read");
        return R.ok(alertService.myAlerts(requesterId, status));
    }

    @Operation(summary = "全部预警（管理者视角）")
    @GetMapping("/list")
    public R<List<Map<String, Object>>> list(@RequestParam(required = false) String status,
                                             @RequestParam(required = false) Long projectId,
                                             @RequestParam(required = false) String level,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:alert:read");
        return R.ok(alertService.list(status, projectId, level));
    }

    @Operation(summary = "预警统计")
    @GetMapping("/summary")
    public R<Map<String, Object>> summary(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:alert:read");
        return R.ok(alertService.summary(requesterId));
    }

    @Operation(summary = "处理预警（HANDLED 已解决 / IGNORED 忽略）")
    @PostMapping("/{alertId}/handle")
    public R<Void> handle(@PathVariable Long alertId,
                          @RequestParam String status,
                          @RequestParam(required = false) String remark,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:alert:handle");
        alertService.handle(alertId, requesterId, status, remark);
        return R.ok();
    }
}
