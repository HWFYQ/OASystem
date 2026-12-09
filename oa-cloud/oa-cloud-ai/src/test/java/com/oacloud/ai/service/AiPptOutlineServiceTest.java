package com.oacloud.ai.service;

import com.oacloud.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * PPT 大纲解析：标准 {slides:[...]}、模型额外包了 ```json 代码块和前后解释文字、
 * 以及空输出/非 JSON 的报错路径。
 */
class AiPptOutlineServiceTest {
    private final AiPptOutlineService service = new AiPptOutlineService();

    @Test void parsesSlides() {
        String raw = "{\"slides\":[{\"title\":\"季度回顾\",\"bullets\":[\"收入增长12%\",\"新增客户8家\"]},"
                + "{\"title\":\"下季度计划\",\"bullets\":[\"拓展华南市场\"]}]}";
        List<Map<String, Object>> slides = service.parse(raw);
        assertEquals(2, slides.size());
        assertEquals("季度回顾", slides.get(0).get("title"));
        assertEquals(2, ((List<?>) slides.get(0).get("bullets")).size());
    }

    @Test void toleratesCodeFenceAndSurroundingText() {
        // 模型常在 JSON 外套“好的，大纲如下”和 ```json 代码块；这里面还多给了一个 extra 字段，应被忽略
        String raw = "好的，大纲如下：\n```json\n{\"slides\":[{\"title\":\"封面\",\"bullets\":[\"汇报\"],\"extra\":1}]}\n```\n希望有用。";
        List<Map<String, Object>> slides = service.parse(raw);
        assertEquals(1, slides.size());
        assertEquals("封面", slides.get(0).get("title"));
    }

    @Test void rejectsMalformedOutput() {
        // 空输出和非 JSON 都要转成业务异常，让上层提示用户重试，不能生成空 PPT
        assertThrows(BusinessException.class, () -> service.parse("这不是 JSON"));
        assertThrows(BusinessException.class, () -> service.parse(""));
    }
}
