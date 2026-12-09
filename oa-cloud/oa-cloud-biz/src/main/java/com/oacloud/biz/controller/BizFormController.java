package com.oacloud.biz.controller;

import com.oacloud.biz.entity.BizForm;
import com.oacloud.biz.service.BizFormService;
import com.oacloud.common.result.R;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.Map;

/**
 * 业务单据对外接口（供各业务模块与流程服务调用）
 */
// @Tag：Swagger 接口分组标签
@Tag(name = "业务单据总线", description = "单据创建、单据-流程绑定、单据查询")
// @RestController：返回值直接序列化为 JSON；@RequestMapping 统一路径前缀
@RestController
@RequestMapping("/api/biz/form")
// @RequiredArgsConstructor：为 final 字段生成构造器注入
@RequiredArgsConstructor
public class BizFormController {

    /** 单据业务接口 */
    private final BizFormService bizFormService;

    /**
     * 单据详情（不存在返回失败）
     */
    @Operation(summary = "单据详情")
    @GetMapping("/{bizId}")
    public R<Map<String, Object>> detail(@PathVariable Long bizId) {
        Map<String, Object> data = bizFormService.detail(bizId);
        return data == null ? R.fail("单据不存在") : R.ok(data);
    }

    @Operation(summary = "按流程ID反查单据")
    @GetMapping("/by-process/{processId}")
    public R<Map<String, Object>> detailByProcess(@PathVariable Long processId) {
        return R.ok(bizFormService.detailByProcess(processId));
    }

    @Operation(summary = "我发起的单据")
    @GetMapping("/my")
    public R<?> myForms(@RequestParam(required = false) String bizType,
                        @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(bizFormService.myForms(requesterId, bizType));
    }

    @Operation(summary = "项目单据流水")
    @GetMapping("/project/{projectId}")
    public R<?> byProject(@PathVariable Long projectId,
                          @RequestParam(required = false) String bizType) {
        return R.ok(bizFormService.formsByProject(projectId, bizType));
    }

    @Operation(summary = "单据列表（按类型/状态）")
    @GetMapping("/list")
    public R<?> list(@RequestParam(required = false) String bizType,
                     @RequestParam(required = false) String status) {
        return R.ok(bizFormService.listByType(bizType, status).stream().map(BizForm::getBizId).toList());
    }

    /**
     * 内部接口：由流程服务在业务单据发起审批时调用，绑定流程并把单据置为审批中。
     */
    @Operation(summary = "绑定流程（内部接口）")
    @PostMapping("/bind-process")
    public R<Void> bindProcess(@RequestBody Map<String, Object> params) {
        String bizType = params.get("bizType") == null ? null : params.get("bizType").toString();
        Long bizId = params.get("bizId") == null ? null : Long.valueOf(params.get("bizId").toString());
        Long processId = params.get("processId") == null ? null : Long.valueOf(params.get("processId").toString());
        if (bizId == null || processId == null) return R.fail("bizId/processId 不能为空");
        bizFormService.bindProcess(bizType, bizId, processId);
        return R.ok();
    }

    /**
     * 内部接口：流程终审后回写单据状态。
     */
    @Operation(summary = "回写单据状态（内部接口）")
    @PostMapping("/status")
    public R<Void> updateStatus(@RequestBody Map<String, Object> params) {
        Long bizId = params.get("bizId") == null ? null : Long.valueOf(params.get("bizId").toString());
        String status = params.get("status") == null ? "APPROVED" : params.get("status").toString();
        if (bizId == null) return R.fail("bizId 不能为空");
        bizFormService.updateStatus(bizId, status);
        return R.ok();
    }

    /**
     * 供业务模块创建单据：body 需含 bizType/title/amount/projectId/formData。
     */
    /**
     * 供业务模块创建单据：body 需含 bizType/title/amount/projectId/formData。
     */
    @Operation(summary = "创建单据")
    @PostMapping
    public R<?> create(@RequestBody Map<String, Object> params,
                       @RequestHeader("X-User-Id") Long requesterId) {
        // 逐字段从 Map 取值并做类型转换（金额用 BigDecimal 保证精度）
        String bizType = params.get("bizType") == null ? null : params.get("bizType").toString();
        if (bizType == null || bizType.isBlank()) return R.fail("bizType 不能为空");
        String title = params.get("title") == null ? null : params.get("title").toString();
        BigDecimal amount = params.get("amount") == null ? null : new BigDecimal(params.get("amount").toString());
        Long projectId = params.get("projectId") == null ? null : Long.valueOf(params.get("projectId").toString());
        @SuppressWarnings("unchecked")
        Map<String, Object> formData = (Map<String, Object>) params.get("formData");
        BizForm form = bizFormService.createForm(bizType, title, amount, projectId, requesterId, formData);
        Map<String, Object> res = new java.util.LinkedHashMap<>();
        res.put("bizId", form.getBizId());
        res.put("bizCode", form.getBizCode());
        res.put("title", form.getTitle());
        res.put("status", form.getStatus());
        return R.ok(res);
    }
}
