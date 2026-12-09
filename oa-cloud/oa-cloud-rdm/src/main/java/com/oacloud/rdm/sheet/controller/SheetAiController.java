package com.oacloud.rdm.sheet.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.sheet.ai.AiFieldExecutor;
import com.oacloud.rdm.sheet.ai.AiFormulaService;
import com.oacloud.rdm.sheet.ai.AiQuotaService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 表格 AI 插件（P3b）。
 *
 * <p>三档开关由 AI 服务与 {@link AiQuotaService} 共同决定：OFF（没配 Key）/ CLOUD / LOCAL。
 * 无论哪一档，接口语义一致——AI 不可用时返回明确原因，不返回假数据。</p>
 */
@Tag(name = "智能表格 AI", description = "AI 字段执行 / 自然语言生成公式 / 额度")
@RestController
@RequestMapping("/api/rdm/sheet/ai")
@RequiredArgsConstructor
public class SheetAiController {

    private final AiFieldExecutor fieldExecutor;
    private final AiFormulaService formulaService;
    private final AiQuotaService quotaService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "AI 额度与开关状态")
    @GetMapping("/quota")
    public R<Map<String, Object>> quota(@RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:view:read");
        return R.ok(quotaService.quota(userId));
    }

    @Operation(summary = "AI 字段清单（按表）")
    @GetMapping("/fields")
    public R<List<Map<String, Object>>> fields(@RequestHeader("X-User-Id") Long userId,
                                               @RequestParam String tableCode) {
        permissionGuard.require(userId, "sheet:view:read");
        return R.ok(fieldExecutor.fields(tableCode));
    }

    @Operation(summary = "执行 AI 字段（对选中的行生成）")
    @PostMapping("/field/run")
    public R<Map<String, Object>> run(@RequestBody Map<String, Object> body,
                                      @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:ai:use");
        String tableCode = str(body.get("tableCode"));
        String fieldKey = str(body.get("fieldKey"));
        if (tableCode.isBlank() || fieldKey.isBlank()) return R.fail("表与字段不能为空");
        boolean force = Boolean.parseBoolean(str(body.get("force")));
        return R.ok(fieldExecutor.run(userId, tableCode, fieldKey, ids(body.get("recordIds")), force));
    }

    @Operation(summary = "自然语言生成公式（结果需人工确认后保存）")
    @PostMapping("/formula")
    public R<Map<String, Object>> formula(@RequestBody Map<String, Object> body,
                                          @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:ai:use");
        String tableCode = str(body.get("tableCode"));
        if (tableCode.isBlank()) return R.fail("请先选择表");
        return R.ok(formulaService.generate(userId, tableCode, str(body.get("naturalLanguage"))));
    }

    private static List<Long> ids(Object raw) {
        List<Long> out = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object o : list) {
                if (o == null) continue;
                try {
                    out.add(Long.parseLong(String.valueOf(o)));
                } catch (NumberFormatException ignore) {
                    // 非数字 id 直接跳过：前端传的是行 _id
                }
            }
        }
        return out;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }
}
