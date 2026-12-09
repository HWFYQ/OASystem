package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmApprovalService;
import com.oacloud.rdm.service.RdmRequirementChangeService;
import com.oacloud.rdm.service.RdmRequirementExcelService;
import com.oacloud.rdm.service.RdmRequirementService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 需求管理：状态机闭环接口（评审进流程中心 / 提测 / 测试结果 / 验收 / 关闭 / 附件 / 日志）
 */
@Tag(name = "研发-需求管理")
@RestController
@RequestMapping("/api/rdm/requirements")
@RequiredArgsConstructor
public class RdmRequirementController {

    private final RdmRequirementService requirementService;
    private final RdmApprovalService approvalService;
    private final RdmRequirementChangeService changeService;
    private final RdmRequirementExcelService excelService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "需求列表（分页 + 视图）")
    @GetMapping
    public R<Map<String, Object>> page(@RequestParam(required = false) String scope,
                                      @RequestParam(required = false) Long projectId,
                                      @RequestParam(required = false) String status,
                                      @RequestParam(required = false) String keyword,
                                      @RequestParam(defaultValue = "1") Long current,
                                      @RequestParam(defaultValue = "20") Long size,
                                      @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:read");
        List<Map<String, Object>> rows = requirementService.page(scope, projectId, status, keyword, requesterId, current, size);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("rows", rows);
        res.put("total", rows.size());
        res.put("current", current);
        res.put("size", size);
        return R.ok(res);
    }

    @Operation(summary = "需求详情（含评审记录/附件/日志/统计）")
    @GetMapping("/{id}/detail")
    public R<Map<String, Object>> detail(@PathVariable Long id,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:read");
        // 惰性对账：评审人在「流程中心」审批时也要把结论同步回需求与变更单
        approvalService.sync();
        Map<String, Object> data = requirementService.detail(id);
        data.put("changes", changeService.list(id, null));
        return R.ok(data);
    }

    @Operation(summary = "批量操作（指派负责人/改优先级/提交评审/开始开发/提测）")
    @PostMapping("/batch")
    public R<Map<String, Object>> batch(@RequestBody Map<String, Object> params,
                                        @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:batch");
        List<Long> ids = parseIds(params.get("ids"));
        Object action = params.get("action");
        if (action == null || String.valueOf(action).isBlank()) {
            throw new IllegalArgumentException("请指定批量操作类型");
        }
        return R.ok(requirementService.batch(ids, String.valueOf(action), params, requesterId));
    }

    @Operation(summary = "需求评论列表")
    @GetMapping("/{id}/comments")
    public R<List<Map<String, Object>>> comments(@PathVariable Long id,
                                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:read");
        return R.ok(requirementService.comments(id));
    }

    @Operation(summary = "发表评论（@ 真实姓名会给对方发通知）")
    @PostMapping("/{id}/comments")
    public R<Map<String, Object>> addComment(@PathVariable Long id,
                                             @RequestBody Map<String, Object> params,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:comment");
        return R.ok(Map.of("commentId", requirementService.addComment(id, requesterId, params)));
    }

    @Operation(summary = "闭环看板（需求-任务-用例-缺陷一条链 + 健康度）")
    @GetMapping("/closure")
    public R<Map<String, Object>> closure(@RequestParam(required = false) String scope,
                                          @RequestParam(required = false) Long projectId,
                                          @RequestParam(required = false) String keyword,
                                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:read");
        return R.ok(requirementService.closureBoard(scope, projectId, keyword, requesterId));
    }

    @Operation(summary = "需求看板（按状态分列）")
    @GetMapping("/board")
    public R<Map<String, Object>> board(@RequestParam(required = false) String scope,
                                        @RequestParam(required = false) Long projectId,
                                        @RequestParam(required = false) String keyword,
                                        @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:read");
        return R.ok(requirementService.board(scope, projectId, keyword, requesterId));
    }

    @Operation(summary = "子需求列表")
    @GetMapping("/{id}/children")
    public R<List<Map<String, Object>>> children(@PathVariable Long id,
                                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:read");
        return R.ok(requirementService.children(id));
    }

    @Operation(summary = "拆分出子需求（继承父需求的项目/迭代）")
    @PostMapping("/{id}/children")
    public R<Map<String, Object>> createChild(@PathVariable Long id,
                                              @RequestBody Map<String, Object> params,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:write");
        String title = params.get("title") == null ? null : String.valueOf(params.get("title")).trim();
        if (title == null || title.isBlank()) throw new IllegalArgumentException("请填写子需求标题");
        Long childId = requirementService.createChild(id, params, requesterId);
        return R.ok(Map.of("childId", childId));
    }

    @Operation(summary = "导出需求（xlsx，按当前筛选条件）")
    @GetMapping("/export")
    public void export(@RequestParam(required = false) String scope,
                       @RequestParam(required = false) Long projectId,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String keyword,
                       @RequestHeader("X-User-Id") Long requesterId,
                       HttpServletResponse response) throws IOException {
        permissionGuard.require(requesterId, "rdm:requirement:export");
        writeExcel(response, "需求列表_%s.xlsx".formatted(LocalDate.now()),
                excelService.export(scope, projectId, status, keyword, requesterId));
    }

    @Operation(summary = "下载需求导入模板")
    @GetMapping("/template")
    public void template(@RequestHeader("X-User-Id") Long requesterId,
                         HttpServletResponse response) throws IOException {
        permissionGuard.require(requesterId, "rdm:requirement:import");
        writeExcel(response, "需求导入模板.xlsx", excelService.template());
    }

    @Operation(summary = "导入需求（xlsx，导入后统一为草稿）")
    @PostMapping("/import")
    public R<Map<String, Object>> importRequirements(@RequestParam(value = "file") MultipartFile file,
                                                     @RequestParam(required = false) Long projectId,
                                                     @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:import");
        return R.ok(excelService.importFile(file, requesterId, projectId));
    }

    @Operation(summary = "我的需求待办数量（待评审/待测试/待验收）")
    @GetMapping("/todo")
    public R<Map<String, Object>> todo(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:read");
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("review", requirementService.page("review", null, null, null, requesterId, 1, 1).size());
        res.put("test", requirementService.page("test", null, null, null, requesterId, 1, 1).size());
        res.put("accept", requirementService.page("accept", null, null, null, requesterId, 1, 1).size());
        return R.ok(res);
    }

    @Operation(summary = "提交评审（生成评审单并发起流程，评审人由项目角色解析）")
    @PostMapping("/{id}/submit-review")
    public R<Map<String, Object>> submitReview(@PathVariable Long id,
                                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:write");
        return R.ok(requirementService.submitReview(id, requesterId));
    }

    @Operation(summary = "评审（通过/驳回，需填写意见）")
    @PostMapping("/{id}/review")
    public R<Void> review(@PathVariable Long id,
                          @RequestBody Map<String, Object> params,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:review");
        boolean pass = !"reject".equalsIgnoreCase(String.valueOf(params.get("result")));
        String comment = params.get("comment") == null ? "" : String.valueOf(params.get("comment"));
        if (comment.isBlank()) throw new com.oacloud.common.exception.BusinessException("请填写评审意见");
        requirementService.review(id, requesterId, pass, comment);
        return R.ok();
    }

    @Operation(summary = "开始开发")
    @PostMapping("/{id}/start-dev")
    public R<Void> startDev(@PathVariable Long id, @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:write");
        requirementService.startDev(id, requesterId);
        return R.ok();
    }

    @Operation(summary = "提交测试（必须已有测试用例）")
    @PostMapping("/{id}/submit-test")
    public R<Map<String, Object>> submitTest(@PathVariable Long id,
                                             @RequestBody Map<String, Object> params,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:test");
        return R.ok(requirementService.submitTest(id, requesterId, params));
    }

    @Operation(summary = "测试结果（通过转待验收，不通过打回开发）")
    @PostMapping("/{id}/test-result")
    public R<Void> testResult(@PathVariable Long id,
                               @RequestBody Map<String, Object> params,
                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:test");
        boolean pass = !"reject".equalsIgnoreCase(String.valueOf(params.get("result")));
        requirementService.testResult(id, requesterId, pass,
                params.get("remark") == null ? "" : String.valueOf(params.get("remark")));
        return R.ok();
    }

    @Operation(summary = "验收（通过置 DONE，不通过打回开发）")
    @PostMapping("/{id}/accept")
    public R<Void> accept(@PathVariable Long id,
                          @RequestBody Map<String, Object> params,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:accept");
        boolean pass = !"reject".equalsIgnoreCase(String.valueOf(params.get("result")));
        requirementService.accept(id, requesterId, pass,
                params.get("remark") == null ? "" : String.valueOf(params.get("remark")),
                parseIds(params.get("fileIds")),
                Boolean.parseBoolean(String.valueOf(params.get("force"))));
        return R.ok();
    }

    @Operation(summary = "关闭需求（不实现，需填原因）")
    @PostMapping("/{id}/close")
    public R<Void> close(@PathVariable Long id,
                         @RequestBody Map<String, Object> params,
                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:write");
        requirementService.close(id, requesterId, params.get("reason") == null ? null : String.valueOf(params.get("reason")));
        return R.ok();
    }

    @Operation(summary = "需求附件列表")
    @GetMapping("/{id}/files")
    public R<List<Map<String, Object>>> files(@PathVariable Long id,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:read");
        return R.ok(requirementService.files(id));
    }

    @Operation(summary = "关联附件（fileId 来自文件中心）")
    @PostMapping("/{id}/files")
    public R<Void> addFile(@PathVariable Long id,
                           @RequestBody Map<String, Object> params,
                           @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:write");
        requirementService.addFile(id,
                params.get("fileId") == null ? null : Long.valueOf(String.valueOf(params.get("fileId"))),
                params.get("fileName") == null ? null : String.valueOf(params.get("fileName")),
                params.get("category") == null ? "DOC" : String.valueOf(params.get("category")),
                requesterId);
        return R.ok();
    }

    @Operation(summary = "移除附件")
    @DeleteMapping("/{id}/files/{fileId}")
    public R<Void> removeFile(@PathVariable Long id,
                              @PathVariable Long fileId,
                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:write");
        requirementService.removeFile(id, fileId, requesterId);
        return R.ok();
    }

    /** 输出 xlsx（文件名做 URL 编码，避免中文名在部分浏览器下乱码） */
    private void writeExcel(HttpServletResponse response, String fileName, byte[] data) throws IOException {
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename*=UTF-8''" + URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20"));
        response.setContentLength(data.length);
        response.getOutputStream().write(data);
        response.getOutputStream().flush();
    }

    /** 解析附件ID列表（前端可能传数组或逗号串） */
    private List<Long> parseIds(Object raw) {
        List<Long> ids = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object o : list) {
                if (o == null) continue;
                try {
                    ids.add(Long.valueOf(String.valueOf(o)));
                } catch (NumberFormatException ignored) {
                }
            }
        } else if (raw != null && !String.valueOf(raw).isBlank()) {
            for (String part : String.valueOf(raw).split(",")) {
                try {
                    ids.add(Long.valueOf(part.trim()));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return ids;
    }

    @Operation(summary = "需求操作日志")
    @GetMapping("/{id}/logs")
    public R<List<Map<String, Object>>> logs(@PathVariable Long id,
                                              @RequestParam(defaultValue = "50") Integer limit,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:read");
        return R.ok(requirementService.logs(id, limit));
    }
}
