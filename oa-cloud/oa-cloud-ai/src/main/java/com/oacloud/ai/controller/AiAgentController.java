package com.oacloud.ai.controller;

import com.oacloud.ai.service.AiAgentService;
import com.oacloud.ai.service.AiPlaybookService;
import com.oacloud.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * AI 智能体：用户只给目标，AI 自主规划、循环调用工具并反思。
 *
 * <p>需 {@code ai:agent:run} 权限。写工具（提交/审批）默认关闭，
 * 需请求显式带 {@code allowWrite=true}。</p>
 *
 * <p>请求体键：goal（目标原话）、allowWrite（是否允许提交/审批等写工具，默认 false）。</p>
 */
@RestController
@RequestMapping("/api/ai/agent")
@RequiredArgsConstructor
public class AiAgentController {

    /** 智能体服务：多轮工具调用与结论生成 */
    private final AiAgentService aiAgentService;
    /** 剧本服务：把成功执行沉淀成可复用经验，并给相似目标推荐剧本 */
    private final AiPlaybookService playbookService;

    /** 执行任务：同步返回完整步骤轨迹与最终结论；成功后自动沉淀为可复用经验 */
    @PostMapping("/run")
    public R<Map<String, Object>> run(@RequestBody Map<String, Object> request, // 请求体 JSON：goal 目标原话、allowWrite 是否允许写操作
                                      @RequestHeader("X-User-Id") Long userId) {
        // run 的两个参数：当前用户，以及请求体（目标、是否允许写操作等）
        Map<String, Object> result = aiAgentService.run(userId, request);
        // 只有跑完（status 为 DONE）并且 toolCalls 真是一个列表时，才把这次步骤记成可复用经验
        if ("DONE".equals(String.valueOf(result.get("status"))) && result.get("toolCalls") instanceof java.util.List<?> calls) {
            @SuppressWarnings("unchecked")
            // 上面只确认了是 List，这里再收成「每项都是 Map」的列表，供 learn 使用
            java.util.List<Map<String, Object>> toolCalls = (java.util.List<Map<String, Object>>) calls;
            // learn 的参数：用户、原始目标、调用过的工具、最终回答
            playbookService.learn(userId, String.valueOf(request.get("goal")), toolCalls,
                    String.valueOf(result.get("answer"))); // 最后一个参数是模型的最终回答
        }
        return R.ok(result); // 轨迹、结论原样回给前端，由前端渲染步骤条
    }
}
