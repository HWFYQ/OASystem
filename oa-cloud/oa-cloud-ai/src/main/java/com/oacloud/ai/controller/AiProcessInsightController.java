package com.oacloud.ai.controller;

import com.oacloud.ai.service.AiProcessInsightService;
import com.oacloud.common.result.R;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * AI 审批摘要与风险预警
 *
 * 权限：ai:process:summary（审批摘要）、ai:process:risk（风险预警）
 */
@Tag(name = "AI 审批洞察", description = "审批摘要与风险预警，辅助审批人快速判断")
@RestController
@RequestMapping("/api/ai/process")
@RequiredArgsConstructor
public class AiProcessInsightController {

    /** 审批洞察服务：生成审批摘要与风险预警，只读不改进程 */
    private final AiProcessInsightService insightService;

    /**
     * 审批摘要：需 ai:process:summary；processId 来自路径 /{processId}/summary，userId 来自请求头。
     * 返回 {processId,processName,processType,applicant,summary,keyPoints,suggestion,suggestionReason,durationMs}。
     * 只读，会调一次模型，不改流程状态也不动审批意见。
     */
    @Operation(summary = "审批摘要：一段话讲清流程要点")
    @GetMapping("/{processId}/summary")
    public R<Map<String, Object>> summary( // 圆括号里两行参数：路径上的流程编号、请求头里的用户编号
            @Parameter(description = "流程ID") @PathVariable Long processId,
            @RequestHeader("X-User-Id") Long userId) {
        // processId 来自路径 /{processId}/summary，userId 来自请求头
        return R.ok(insightService.summary(userId, processId));
    }

    /**
     * 风险预警：需 ai:process:risk；processId 来自路径 /{processId}/risk。
     * 返回 {processId,processName,riskCount,riskScore,level(high/medium/low),risks,historyCount,durationMs}。
     * 只读分析，风险结论只作提示，不会自动驳回或加签。
     */
    @Operation(summary = "风险预警：结合申请人历史识别异常")
    @GetMapping("/{processId}/risk")
    public R<Map<String, Object>> risk( // 参数同 summary：路径上的流程编号、请求头里的用户编号
            @Parameter(description = "流程ID") @PathVariable Long processId,
            @RequestHeader("X-User-Id") Long userId) {
        // 参数顺序和 summary 一样：先用户，再流程编号
        return R.ok(insightService.risk(userId, processId));
    }
}
