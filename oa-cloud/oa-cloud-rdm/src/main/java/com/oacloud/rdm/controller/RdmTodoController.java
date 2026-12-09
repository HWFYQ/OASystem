package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmTodoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 研发待办中心：跨阶段汇总"等我动手"的事。
 *
 * <p>只读汇总，不含写操作——要处理请点进去到各业务页面做，
 * 那里的校验（评审卡合并、故障必须填根因……）才是完整的。</p>
 */
@Tag(name = "研发-我的待办")
@RestController
@RequestMapping("/api/rdm/my")
@RequiredArgsConstructor
public class RdmTodoController {

    private final RdmTodoService todoService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "我的待办汇总（评审 / 问题项 / 产出物 / 故障 / 工单 / 告警 / 部署 / 合并请求）")
    @GetMapping("/work")
    public R<Map<String, Object>> work(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(todoService.myWork(requesterId));
    }
}
