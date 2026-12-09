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
import java.util.Map;

/**
 * 把定时任务模型输出的 PPT 大纲文本解析成结构化 slides。
 * 模型只出 JSON 文本，pptx 二进制由 AiArtifactService 用 POI 渲染。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiPptOutlineService {

    /** 大纲提示词：只让模型吐 JSON（每页标题 + 要点），页数与要点数都限死，防止生成超大 pptx */
    public static final String SYSTEM_PROMPT = """
            你是演示文稿大纲助手。只输出 JSON，不要任何解释文字、不要 markdown 代码块标记。
            输出格式：{"slides":[{"title":"页标题","bullets":["要点1","要点2","要点3"]}]}
            生成 5 到 12 页，每页 2 到 5 个要点。要点要具体、有信息量，不要空话。
            内容只能来自用户提供的信息，不得编造具体数字、人名或事实。
            """;

    /** 从模型输出里提取 slides；兼容模型偶尔包裹 ```json 代码块的情况。 */
    public List<Map<String, Object>> parse(String raw) {
        if (raw == null || raw.isBlank()) throw new BusinessException("模型未返回 PPT 大纲");
        String cleaned = raw.strip();
        // 模型偶尔把 JSON 包在 ```json 代码块里：去掉第一行围栏和结尾的 ``` 再解析
        if (cleaned.startsWith("```")) {
            int first = cleaned.indexOf('\n');
            int last = cleaned.lastIndexOf("```");
            if (first > 0 && last > first) cleaned = cleaned.substring(first + 1, last).strip();
        }
        // 系统提示词会在 JSON 指令后拼日期/身份说明，模型有时会把这些文字带进输出；
        // 这里截取第一个完整 JSON 对象或数组，避免被前后缀文字干扰。
        if (!cleaned.startsWith("{") && !cleaned.startsWith("[")) {
            int objStart = cleaned.indexOf('{');
            int arrStart = cleaned.indexOf('[');
            int start = objStart < 0 ? arrStart : arrStart < 0 ? objStart : Math.min(objStart, arrStart);
            if (start >= 0) cleaned = cleaned.substring(start);
        }
        // 从后往前找最后一个 } / ]：后面可能跟着解释文字，取最后一个才能包住完整 JSON
        if (cleaned.startsWith("{")) {
            int end = cleaned.lastIndexOf('}');
            if (end > 0) cleaned = cleaned.substring(0, end + 1);
        } else if (cleaned.startsWith("[")) {
            int end = cleaned.lastIndexOf(']');
            if (end > 0) cleaned = cleaned.substring(0, end + 1);
        }
        JSONArray array;
        try {
            // 先按约定格式 {"slides":[...]} 解析；成功但没有 slides 键时 array 为 null，交给下面的裸数组兜底
            JSONObject obj = JSON.parseObject(cleaned);
            array = obj == null ? null : obj.getJSONArray("slides");
        } catch (Exception e) {
            // 有些模型直接返回数组而不是 {slides:[...]}
            try { array = JSON.parseArray(cleaned); } catch (Exception ignored) { array = null; }
        }
        if (array == null || array.isEmpty()) throw new BusinessException("PPT 大纲格式不正确，请重试");
        List<Map<String, Object>> slides = new ArrayList<>();
        // 最多 50 页：模型可能一次输出超长列表，超出部分直接丢弃，避免生成超大 pptx
        for (int i = 0; i < array.size() && i < 50; i++) {
            Object item = array.get(i);
            // 模式匹配 instanceof：不是 JSONObject 的条目（数组里混进字符串等）直接跳过，拿不到 slideObj 就 continue
            if (!(item instanceof JSONObject slideObj)) continue;
            String title = slideObj.getString("title");
            if (title == null || title.isBlank()) title = "第" + (i + 1) + "页";
            List<String> bullets = new ArrayList<>();
            JSONArray bs = slideObj.getJSONArray("bullets");
            // 每页最多 20 条要点、单条超过 500 字截断，防止单页文字过多撑破版面
            if (bs != null) for (int j = 0; j < bs.size() && j < 20; j++) {
                String b = bs.getString(j);
                if (b != null && !b.isBlank()) bullets.add(b.length() > 500 ? b.substring(0, 500) : b);
            }
            // 要点全被过滤掉时补一条占位文字，保证渲染出来的每页至少有一行内容
            if (bullets.isEmpty()) bullets.add("（暂无要点）");
            // 标题超过 200 字截断，对齐 pptx 渲染时标题行能放下的长度
            slides.add(Map.of("title", title.length() > 200 ? title.substring(0, 200) : title, "bullets", bullets));
        }
        if (slides.isEmpty()) throw new BusinessException("PPT 大纲没有有效页面");
        return slides;
    }
}
