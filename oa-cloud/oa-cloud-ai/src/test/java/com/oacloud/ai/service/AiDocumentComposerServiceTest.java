package com.oacloud.ai.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 文档撰写编排回归：先用模型出大纲、再逐章要正文，验证章节按大纲顺序拼接，非 JSON 大纲直接报错。 */
class AiDocumentComposerServiceTest {

    @Test void composesSectionsInOrder() {
        var completion = mock(AiCompletionService.class);
        // 按提示词区分两轮调用：出大纲那次以「文档主题」开头，写正文那次带「章节标题：xxx」，模拟真实的两次模型调用
        when(completion.complete(anyString(), anyString())).thenAnswer(call -> {
            String prompt = call.getArgument(1);
            if (prompt.startsWith("文档主题")) {
                return "{\"chapters\":[{\"index\":1,\"title\":\"背景\",\"points\":[\"现状\"]},"
                        + "{\"index\":2,\"title\":\"方案\",\"points\":[\"步骤一\",\"步骤二\"]}]}";
            }
            if (prompt.contains("章节标题：背景")) return "本项目旨在提升效率。";
            if (prompt.contains("章节标题：方案")) return "第一步，调研。第二步，实施。";
            return "未预期提示词";
        });
        var service = new AiDocumentComposerService(completion);
        String doc = service.compose("写一份项目方案");

        assertTrue(doc.startsWith("# 写一份项目方案"));
        assertTrue(doc.contains("## 背景"));
        assertTrue(doc.contains("本项目旨在提升效率。"));
        assertTrue(doc.contains("## 方案"));
        assertTrue(doc.contains("第一步，调研。"));
        assertTrue(doc.indexOf("## 背景") < doc.indexOf("## 方案"));
    }

    @Test void rejectsBadOutline() {
        var completion = mock(AiCompletionService.class);
        when(completion.complete(anyString(), anyString())).thenReturn("这不是 JSON");
        var service = new AiDocumentComposerService(completion);
        assertThrows(com.oacloud.common.exception.BusinessException.class, () -> service.compose("随便写点"));
    }
}
