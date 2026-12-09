package com.oacloud.system.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.system.dto.PayslipDTO;
import com.oacloud.system.service.PayslipService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * 工资条管理 Controller
 */
@Tag(name = "工资条管理", description = "工资条维护、发布、批量发送")
@RestController
@RequestMapping("/api/salary/payslip")
@RequiredArgsConstructor
@Validated
public class PayslipController {

    private final PayslipService payslipService;
    private final PermissionGuard permissionGuard;

    /** 内部服务令牌：提成发放接口只对兄弟服务开放，不跟着用户权限走 */
    @Value("${oa.internal.token:oa-internal-2026}")
    private String internalToken;

    @Operation(summary = "分页查询工资条")
    @GetMapping("/page")
    public R<PageResult<Map<String, Object>>> page(
            @RequestParam(defaultValue = "1") Long current,
            @RequestParam(defaultValue = "10") Long size,
            @RequestParam(required = false) String employeeName,
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) Integer month,
            @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "salary:payslip:read");
        Page<Map<String, Object>> page = new Page<>(current, size);
        return R.ok(payslipService.page(page, employeeName, year, month));
    }

    @Operation(summary = "员工自助：我的工资条（仅本人已发布的）")
    @GetMapping("/my")
    public R<List<Map<String, Object>>> my(@RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(payslipService.my(requesterId));
    }

    @Operation(summary = "可选员工列表（新增/编辑工资条用）")
    @GetMapping("/employees")
    public R<List<Map<String, Object>>> employees(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "salary:payslip:write");
        return R.ok(payslipService.listEmployees());
    }

    @Operation(summary = "按年月汇总统计")
    @GetMapping("/summary")
    public R<Map<String, Object>> summary(@RequestParam(required = false) Integer year,
                                          @RequestParam(required = false) Integer month,
                                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "salary:payslip:read");
        return R.ok(payslipService.summary(year, month));
    }

    @Operation(summary = "获取工资条详情")
    @GetMapping("/{id}")
    public R<Map<String, Object>> getById(@PathVariable Long id,
                                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "salary:payslip:read");
        return R.ok(payslipService.getById(id));
    }

    @Operation(summary = "新增或更新工资条")
    @PostMapping
    public R<Long> saveOrUpdate(@RequestBody @Validated PayslipDTO dto,
                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "salary:payslip:write");
        return R.ok(payslipService.saveOrUpdate(dto, requesterId));
    }

    @Operation(summary = "删除工资条")
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "salary:payslip:write");
        return payslipService.delete(id) ? R.ok() : R.fail("删除失败");
    }

    @Operation(summary = "发布工资条（并同步发送邮件给员工）")
    @PostMapping("/{id}/publish")
    public R<Map<String, Object>> publish(@PathVariable Long id,
                                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "salary:payslip:write");
        return R.ok(payslipService.publish(id, requesterId));
    }

    @Operation(summary = "批量发送工资条到员工邮箱")
    @PostMapping("/batchSend")
    public R<Map<String, Object>> batchSend(@RequestBody List<Long> ids,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "salary:payslip:send");
        return payslipService.batchSend(ids, requesterId);
    }

    @Operation(summary = "批量导入工资条")
    @PostMapping("/import")
    public R<Map<String, Object>> importExcel(@RequestParam("file") MultipartFile file,
                                                @RequestHeader("X-User-Id") Long requesterId) throws Exception {
        permissionGuard.require(requesterId, "salary:payslip:write");
        return payslipService.importFromExcel(file, requesterId);
    }

    @Operation(summary = "追加提成工资项（内部调用，按 bizKey 幂等）")
    @PostMapping("/commission/append")
    public R<Map<String, Object>> appendCommission(
            @RequestBody Map<String, Object> params,
            @RequestHeader(value = "X-Internal-Token", required = false) String token,
            @RequestHeader(value = "X-User-Id", required = false) Long requesterId) {
        /* 这个接口能给任意员工加工资项，不能跟着普通接口裸奔：只认内部令牌 */
        if (token == null || !token.equals(internalToken)) {
            return R.fail("无权调用内部接口");
        }
        return R.ok(payslipService.appendCommissionItem(params, requesterId));
    }

    @Operation(summary = "下载工资条导入模板")
    @GetMapping("/template")
    public ResponseEntity<Resource> downloadTemplate(@RequestHeader("X-User-Id") Long requesterId) throws Exception {
        permissionGuard.require(requesterId, "salary:payslip:write");
        byte[] bytes = payslipService.generateTemplate();
        String encoded = URLEncoder.encode("工资条导入模板.xlsx", StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded)
                .body(new ByteArrayResource(bytes));
    }
}