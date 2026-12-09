package com.oacloud.ai.service;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 长文档分段生成编排：绕开 GLM Flash 单次 4K 输出限制。
 * 先让模型产出章节大纲（短），再逐章生成正文（每段受控），最后拼接成完整文本交给产物服务。
 * 所有编排逻辑在后端完成，模型每次只看到一个小任务，前端无感。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiDocumentComposerService {

    /** 一次性文本生成：先出章节大纲，再逐章写正文（每章一次调用，绕开单次输出上限） */
    private final AiCompletionService completion;

    // 大纲提示词：只让模型吐 JSON，章节 3-8 章、每章 2-5 个要点，控制后续调用次数和总长度
    private static final String OUTLINE_SYSTEM = """
            你是文档大纲助手。只输出 JSON，不要任何解释文字、不要 markdown 代码块标记。
            输出格式：{"chapters":[{"index":1,"title":"章节标题","points":["要点1","要点2"]}]}
            章节数控制在 3 到 8 章，每章要点 2 到 5 条，全部使用中文。
            """;

    // 正文提示词：一次只写一章，直接输出正文，不要标题和 markdown，避免拼接时重复
    private static final String SECTION_SYSTEM = """
            你是公文写作助手。根据所给章节标题与要点，写一段正式、完整、通顺的正文。
            直接输出正文文字，不要重复章节标题，不要 markdown 标记，不要写"以下是"之类的引导语。
            """;

    /** 按大纲分段生成完整文档正文。topic 是用户原始需求，可带上已查询到的真实数据。 */
    public String compose(String topic) {
        if (topic == null || topic.isBlank()) throw new BusinessException("文档主题不能为空");
        // topic 超过 12000 字会让每章 prompt 都超长，直接拒绝
        if (topic.length() > 12000) throw new BusinessException("文档需求过长，请精简后重试");

        // 第一步只要大纲（短），拿到章节列表后再逐章生成，绕开单次输出上限
        String outlineRaw = completion.complete(OUTLINE_SYSTEM, "文档主题：" + topic);
        // 解析 {"chapters":[...]}：模型输出被代码块或说明文字包裹时，parseArray 内部先清洗；解析失败返回空数组
        JSONArray chapters = parseArray(outlineRaw, "chapters");
        // 大纲解析失败或为空就直接报错，避免生成一篇没有结构的文档
        if (chapters.isEmpty()) throw new BusinessException("未能生成文档大纲，请换个说法重试");

        // 文档先写一级标题，章节标题统一用二级标题，拼成 Markdown
        StringBuilder document = new StringBuilder();
        document.append("# ").append(titleOf(topic)).append("\n\n");
        for (int i = 0; i < chapters.size(); i++) {
            JSONObject chapter = chapters.getJSONObject(i);
            String title = chapter.getString("title");
            // 章标题缺失时用序号兜底，避免输出空标题
            if (title == null || title.isBlank()) title = "第" + (i + 1) + "章";
            // 大纲里的 points 是字符串数组，过滤空值后拼成本章写作要点
            List<String> points = new ArrayList<>();
            JSONArray pointArray = chapter.getJSONArray("points");
            if (pointArray != null) for (int p = 0; p < pointArray.size(); p++) {
                String point = pointArray.getString(p);
                if (point != null && !point.isBlank()) points.add(point);
            }
            // 每章把标题、要点和原文主题一起给模型，保证前后文一致
            String sectionPrompt = "章节标题：" + title + "\n本章要点：\n" + String.join("\n", points)
                    + "\n\n全文主题与素材：\n" + topic;
            String body = completion.complete(SECTION_SYSTEM, sectionPrompt);
            // 模型有时会返回空正文，直接报错比悄悄少一章好
            if (body == null || body.isBlank()) throw new BusinessException("第" + (i + 1) + "章正文生成失败");
            document.append("## ").append(title).append("\n\n");
            // 正文按行 strip 后重排，去掉模型自带的空行和缩进
            for (String line : body.split("\\R")) {
                String trimmed = line.strip();
                if (!trimmed.isEmpty()) document.append(trimmed).append("\n");
            }
            // 每章之间空一行，保持 Markdown 段落清晰
            document.append("\n");
            // 总长超过 9 万字符就停：再拼下去会超出下游产物服务的处理能力
            if (document.length() > 90000) {
                log.warn("长文档生成达到长度上限，已截断后继续组装 userId 无关");
                break;
            }
        }
        return document.toString();
    }

    /** 解析模型返回的 JSON 数组字段（如 chapters）；模型输出格式不稳定，这里统一剥代码块并兜底。 */
    private JSONArray parseArray(String raw, String key) {
        try {
            String cleaned = raw == null ? "" : raw.strip();
            // 模型有时会用 ```json 包住结果，先剥掉首尾代码块标记再解析
            if (cleaned.startsWith("```")) {
                int first = cleaned.indexOf('\n');
                // lastIndexOf 找最后一个 ```，避免正文里提到代码块时截错
                int last = cleaned.lastIndexOf("```");
                if (first > 0 && last > first) cleaned = cleaned.substring(first + 1, last).strip();
            }
            JSONObject obj = JSON.parseObject(cleaned);
            return obj == null ? new JSONArray() : obj.getJSONArray(key);
        } catch (Exception e) {
            // 解析失败或字段缺失返回空数组，由上层提示「未能生成大纲」
            log.warn("文档大纲解析失败：{}", e.getMessage());
            return new JSONArray();
        }
    }

    /** 从需求里截一个像样的标题：优先取首行，太长则截断。 */
    private String titleOf(String topic) {
        // 取需求首行当标题，超过 60 字截断，避免一级标题过长
        String first = topic.split("\\R", 2)[0].strip();
        return first.length() > 60 ? first.substring(0, 60) : first;
    }
}
