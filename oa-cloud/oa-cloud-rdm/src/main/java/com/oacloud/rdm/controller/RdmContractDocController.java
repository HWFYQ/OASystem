package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmContractDocService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 合同模块（仿 RuoYi）：合同模板库 + 合同台账/起草。
 */
@RestController
@RequestMapping("/api/rdm/ct")
@RequiredArgsConstructor
public class RdmContractDocController {

    private final RdmContractDocService service;
    private final PermissionGuard permissionGuard;

    /* ---- 模板 ---- */

    @GetMapping("/templates")
    public R<Map<String, Object>> templates(@RequestParam(required = false) String keyword,
                                            @RequestParam(required = false) String type,
                                            @RequestParam(required = false) String status,
                                            @RequestHeader("X-User-Id") Long userId) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("list", service.templates(keyword, type, status));
        m.put("stats", service.templateStats());
        return R.ok(m);
    }

    @GetMapping("/templates/{tplId}")
    public R<Map<String, Object>> templateDetail(@PathVariable Long tplId) {
        return R.ok(service.templateDetail(tplId));
    }

    @PostMapping("/templates")
    public R<Long> createTemplate(@RequestBody Map<String, Object> body, @RequestHeader("X-User-Id") Long userId) {
        return R.ok(service.createTemplate(userId, body));
    }

    @PutMapping("/templates")
    public R<Void> updateTemplate(@RequestBody Map<String, Object> body) {
        service.updateTemplate(body);
        return R.ok();
    }

    @DeleteMapping("/templates/{tplId}")
    public R<Void> deleteTemplate(@PathVariable Long tplId) {
        service.deleteTemplate(tplId);
        return R.ok();
    }

    /* ---- 合同台账/起草 ---- */

    @GetMapping("/docs")
    public R<Map<String, Object>> docs(@RequestParam(required = false) String tab,
                                       @RequestParam(required = false) String keyword,
                                       @RequestParam(required = false) String type,
                                       @RequestHeader("X-User-Id") Long userId) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("list", service.docs(tab, keyword, type));
        m.put("stats", service.docStats());
        return R.ok(m);
    }

    @GetMapping("/docs/{contractId}")
    public R<Map<String, Object>> docDetail(@PathVariable Long contractId) {
        return R.ok(service.docDetail(contractId));
    }

    @PostMapping("/docs")
    public R<Long> createDoc(@RequestBody Map<String, Object> body, @RequestHeader("X-User-Id") Long userId) {
        return R.ok(service.createDoc(userId, body));
    }

    @PutMapping("/docs/{contractId}")
    public R<Void> updateDoc(@PathVariable Long contractId, @RequestBody Map<String, Object> body) {
        service.updateDoc(contractId, body);
        return R.ok();
    }

    @PostMapping("/docs/{contractId}/submit")
    public R<Map<String, Object>> submitDoc(@PathVariable Long contractId, @RequestHeader("X-User-Id") Long userId) {
        return R.ok(service.submitDoc(userId, contractId));
    }

    @PostMapping("/docs/{contractId}/progress")
    public R<Void> recordProgress(@PathVariable Long contractId, @RequestBody Map<String, Object> body) {
        service.recordProgress(contractId, new java.math.BigDecimal(String.valueOf(body.get("progress"))));
        return R.ok();
    }

    @PostMapping("/docs/{contractId}/status")
    public R<Void> changeStatus(@PathVariable Long contractId, @RequestBody Map<String, Object> body) {
        service.changeStatus(contractId, String.valueOf(body.get("status")));
        return R.ok();
    }

    /** 模板渲染预览/生成 */
    @PostMapping("/render")
    public R<Map<String, Object>> render(@RequestBody Map<String, Object> body, @RequestHeader("X-User-Id") Long userId) {
        Object tplObj = body.get("tplId");
        if (tplObj == null || String.valueOf(tplObj).isBlank()) return R.fail("缺少模板");
        Map<String, Object> tpl = service.templateDetail(Long.valueOf(String.valueOf(tplObj)));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("content", service.renderTemplate(tpl, body));
        m.put("tplName", tpl.get("tpl_name"));
        return R.ok(m);
    }

    /* ---- 签署扫描件 ---- */

    /** 登记扫描件。文件已由文件服务保存，这里只把 fileId 挂到合同上 */
    @PostMapping("/docs/{contractId}/scan")
    public R<Map<String, Object>> setScan(@PathVariable Long contractId,
                                          @RequestBody Map<String, Object> body,
                                          @RequestHeader("X-User-Id") Long userId) {
        return R.ok(service.setScan(contractId, body, userId));
    }

    /** 移除扫描件 */
    @DeleteMapping("/docs/{contractId}/scan")
    public R<Void> clearScan(@PathVariable Long contractId) {
        service.clearScan(contractId);
        return R.ok();
    }
}
