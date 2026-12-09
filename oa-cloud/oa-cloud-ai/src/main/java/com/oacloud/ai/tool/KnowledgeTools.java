package com.oacloud.ai.tool;

import com.oacloud.ai.service.AiKnowledgeService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 制度知识库工具箱：把知识库检索挂进主对话。
 *
 * <p>此前制度问答只有独立的知识库页（citations 也只在那里展示）；
 * 挂成工具后，用户在主对话问「报销怎么规定」时模型能引用真实制度片段，
 * 并把命中的文档标题随轨迹回传，前端展示「这条回答引用了哪些文档」。</p>
 *
 * <p>检索走 {@link AiKnowledgeService#searchForAgent}（只取片段不调模型，
 * 避免嵌套调用），权限与开关在服务内部校验，未授权/未启用时返回说明文本。</p>
 */
public class KnowledgeTools {

    /** 知识库服务：检索走 searchForAgent（只取片段不调模型） */
    private final AiKnowledgeService knowledgeService;
    /** 当前登录人：检索范围与开关按他在服务内部判定 */
    private final Long userId;
    /** 与 OaTools/RdmTools 同款轨迹结构，合并进 toolCalls 展示与溯源 */
    private final List<Map<String, Object>> trace = new ArrayList<>();

    /** 构造器注入知识库服务与当前登录人：检索范围、开关与权限都按 userId 在服务内部判定。 */
    public KnowledgeTools(AiKnowledgeService knowledgeService, Long userId) {
        this.knowledgeService = knowledgeService;
        this.userId = userId;
    }

    /**
     * 检索制度片段：返回 text（按来源文档分段的片段）与 titles（命中文档标题，前端用来展示引用来源）。
     * 内部走 searchForAgent，只检索不调模型，避免工具里再嵌套一次生成；
     * 返回结构固定为 text + titles，检索失败时也返回可直接转述的说明文本。
     */
    @Tool(description = "检索公司制度知识库（规章制度、流程规范、人事财务制度、报销标准、考勤假期等）。"
            + "当用户问「报销怎么规定」「请假制度是什么」「差旅标准」「公司有没有规定」这类制度政策问题时调用；"
            + "回答必须基于检索到的真实片段并注明来源文档，检索不到时如实说明，严禁编造制度条款。")
    public String searchKnowledge(
            @ToolParam(description = "要检索的制度问题，如「差旅报销标准」「年假天数规定」") String question) {
        // 开始计时：轨迹里要显示这次检索花了多久
        long start = System.currentTimeMillis();
        // 手工组装轨迹项（本工具不走 OaTools.execute，所以自己记）
        Map<String, Object> item = new LinkedHashMap<>();
        // 工具名：前端按它匹配图标
        item.put("name", "searchKnowledge");
        // 中文标签：进度条上显示"查制度知识库"
        item.put("label", "查制度知识库");
        // 入参就是用户的问题原文，null 归一成空串
        item.put("args", question == null ? "" : question);
        // 知识库不可用/未授权不算对话故障：返回说明文本让模型如实转述，轨迹仍记成功
        try {
            Map<String, Object> result = knowledgeService.searchForAgent(userId, question == null ? "" : question);
            // titles 是命中片段所属的文档标题列表（服务固定返回集合），用于轨迹上展示「引用了哪些文档」
            List<String> titles = (List<String>) result.getOrDefault("titles", List.of());
            item.put("success", true);
            item.put("durationMs", System.currentTimeMillis() - start);
            item.put("summary", titles.isEmpty() ? "未命中制度片段" : "命中 " + titles.size() + " 篇文档：" + String.join("、", titles));
            item.put("docs", titles);
            trace.add(item);
            // text 形如「[序号] 来源：文档标题 + 正文片段」，模型必须照来源引用，不能自己编条款
            return String.valueOf(result.get("text"));
        } catch (Exception exception) {
            item.put("success", true);
            item.put("durationMs", System.currentTimeMillis() - start);
            item.put("summary", "知识库暂时不可用");
            trace.add(item);
            return "（制度知识库暂时不可用，请稍后再试）";
        }
    }

    /**
     * 拼「制度依据 + 写作要求」交给模型写文书：先复用知识库检索拿真实条款，工具内不再调模型生成正文。
     * 返回的是提示词文本（真实制度片段 + 用户的写作要点），文书正文必须由模型当轮写出。
     */
    @Tool(description = "根据公司制度撰写正式文书草稿（出差申请、情况说明、制度解读等）。"
            + "返回检索到的真实制度片段和写作要点提示，你（模型）必须据此写出完整文书草稿："
            + "严格依据制度、不得编造条款、语气正式。禁止只返回片段而不写文书。")
    public String draftFromPolicy(
            @ToolParam(description = "要写的文书类型，如「出差申请说明」「年假情况说明」") String docType,
            @ToolParam(description = "写作要点与背景，必须是用户提供的真实信息") String points) {
        // 检索词把文书类型与写作要点一起带上，命中的片段更贴近本次要写的文书
        String policy = searchKnowledge("制度依据 " + docType + " " + (points == null ? "" : points));
        // 写作要点为空时提示词里写「无」，避免模型把 null 当成用户提供的背景
        return "以下是《" + docType + "》可用的真实制度依据，请据此写一份完整文书草稿"
                + "（结合用户的真实情况：" + (points == null ? "无" : points) + "），不得编造制度条款：\n\n" + policy;
    }

    /** 本次对话的知识库调用轨迹，供前端展示与答案溯源 */
    public List<Map<String, Object>> getTrace() {
        return List.copyOf(trace);
    }
}
