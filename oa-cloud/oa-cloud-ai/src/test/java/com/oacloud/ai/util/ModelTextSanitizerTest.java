package com.oacloud.ai.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 模型输出清洗：去掉模型编造的 sandbox:/mnt/data 下载链接（保留可读文件名），
 * 正常业务文本必须原样保留。
 */
class ModelTextSanitizerTest {

    @Test void removesSandboxMarkdownLinkButKeepsLabel() {
        // 链接里是 URL 编码的中文文件名：清洗后保留“工作总结.docx”，并替换成去产物列表下载的提示
        String raw = "已生成文档：[工作总结.docx](sandbox:/sandbox/abc/%E5%B7%A5%E4%BD%9C.docx)。请查收。";
        String clean = ModelTextSanitizer.clean(raw);
        assertTrue(clean.contains("工作总结.docx"));
        assertFalse(clean.contains("sandbox"));
        assertTrue(clean.contains("请在下方产物列表中下载"));
    }

    @Test void removesBareSandboxAndMntPaths() {
        // 裸链接和 /mnt/data 路径没有可读文件名，直接整段删掉
        String raw = "下载：sandbox:/mnt/data/report.xlsx 或 /mnt/data/report.xlsx";
        String clean = ModelTextSanitizer.clean(raw);
        // 清洗后两种假链接都不应残留
        assertFalse(clean.contains("sandbox"));
        assertFalse(clean.contains("/mnt/data"));
    }

    @Test void keepsNormalContent() {
        // 不含假链接的正常业务文本不能被清洗逻辑误改
        String raw = "本次考勤共迟到2次，请知悉。";
        assertEquals(raw, ModelTextSanitizer.clean(raw));
    }
}
