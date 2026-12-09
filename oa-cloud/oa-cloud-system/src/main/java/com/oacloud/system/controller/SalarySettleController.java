package com.oacloud.system.controller;

import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.system.dto.SalaryProfileDTO;
import com.oacloud.system.service.SalarySettlementService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 工资条自动结算 Controller：一键结算、薪酬档案、结算口径配置
 */
@Tag(name = "工资条结算", description = "一键结算、薪酬档案维护、社保公积金个税口径")
@RestController
@RequestMapping("/api/salary")
@RequiredArgsConstructor
@Validated
public class SalarySettleController {

    private final SalarySettlementService salarySettlementService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "一键结算指定年月工资条")
    @PostMapping("/payslip/settle")
    public R<Map<String, Object>> settle(@RequestBody Map<String, Integer> body,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "salary:payslip:write");
        return R.ok(salarySettlementService.settle(body.get("year"), body.get("month"), requesterId));
    }

    @Operation(summary = "薪酬档案分页列表（在职员工+最新版本）")
    @GetMapping("/profile/list")
    public R<PageResult<Map<String, Object>>> listProfiles(@RequestParam(required = false) String keyword,
                                                           @RequestParam(defaultValue = "1") Long current,
                                                           @RequestParam(defaultValue = "10") Long size,
                                                           @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "salary:payslip:read");
        return R.ok(salarySettlementService.listProfiles(keyword, current, size));
    }

    @Operation(summary = "保存薪酬档案（插入新版本，调薪留痕）")
    @PostMapping("/profile/save")
    public R<Long> saveProfile(@RequestBody @Valid SalaryProfileDTO dto,
                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "salary:payslip:write");
        return R.ok(salarySettlementService.saveProfile(dto, requesterId));
    }

    @Operation(summary = "结算口径配置：缴费参数+个税税率表")
    @GetMapping("/config")
    public R<Map<String, Object>> getConfig(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "salary:payslip:read");
        return R.ok(salarySettlementService.getConfig());
    }
}