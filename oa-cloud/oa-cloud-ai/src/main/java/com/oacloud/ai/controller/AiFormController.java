package com.oacloud.ai.controller;

import com.oacloud.ai.service.AiFormService;
import com.oacloud.common.result.R;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * AI 智能填单与合规预审
 *
 * <p>【演示功能·AI 表单助手】对外暴露三个接口：
 * 自然语言转结构化表单（/fill）、提交前合规预审（/precheck）、
 * 可支持的流程类型清单（/types）。</p>
 *
 * <p>注意：AI 只负责“生成待确认的字段”与“列出问题”，不直接发起或提交流程，
 * 真正的提交仍走 oa-cloud-process 的业务接口，避免模型越权操作数据。</p>
 *
 * 权限：ai:form:fill（智能填单）、ai:form:precheck（合规预审）
 */
@Tag(name = "AI 表单助手", description = "自然语言填单与提交前合规预审")
@RestController
@RequestMapping("/api/ai/form")
@RequiredArgsConstructor
public class AiFormController {

    /** 表单助手服务：自然语言填单 + 提交前合规预审 */
    private final AiFormService aiFormService;

    /**
     * 智能填单：把一句自然语言描述转成该流程类型的结构化表单字段。
     *
     * @param params 请求体，需包含 processType（流程类型）与 description（自然语言描述）
     * @param userId 网关鉴权后透传的当前登录用户ID，用于权限校验与自动填充联系电话
     */
    @Operation(summary = "智能填单：自然语言描述转结构化表单")
    @PostMapping("/fill")
    public R<Map<String, Object>> fill(@RequestBody Map<String, Object> params, // 请求体：processType 流程类型、description 自然语言描述
                                       @RequestHeader("X-User-Id") Long userId) {
        // 返回结构随流程类型动态变化，故用 Map 承载；统一包在 R 里由前端按 code 判断成败
        return R.ok(aiFormService.fill(userId, params));
    }

    // 请求头 X-User-Id 由网关透传，就是下面的 userId 参数；本接口只读，不改表单数据
    /** 需 ai:form:precheck；只列必填缺失与合规问题，不发单也不提交，真正提交仍走流程服务。 */
    @Operation(summary = "合规预审：提交前检查表单问题")
    @PostMapping("/precheck")
    public R<Map<String, Object>> precheck(@RequestBody Map<String, Object> params, // 请求体：待检查的表单内容与流程类型
                                           @RequestHeader("X-User-Id") Long userId) {
        return R.ok(aiFormService.precheck(userId, params)); // 返回必填缺失与合规问题清单，不改动任何数据
    }
    // @Operation：接口描述注解，Swagger 页面上会显示 summary 里的那句中文
    /** 不加登录用户参数：纯配置数据，前端据此决定「智能填单」支持哪些流程类型。 */
    @Operation(summary = "支持智能填单的流程类型与字段")
    @GetMapping("/types")
    public R<List<Map<String, Object>>> types() { // 无参数：纯配置数据，不需要登录人
        return R.ok(aiFormService.supportedTypes()); // 返回 [{type,label,fields}]，前端据此渲染流程类型下拉
    }
}