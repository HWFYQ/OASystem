package com.oacloud.ai.controller;

import com.oacloud.ai.service.AiDocumentParseService;
import com.oacloud.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * AI 文档解析：上传 PDF/Word/Excel/图片，提取结构化文字。
 * 结果落库返回 documentId，可在 AI 助手对话里引用该 ID 继续处理。
 * 解析需 {@code ai:vision:recognize} 权限。
 *
 * <p>请求体键：fileName（带扩展名，决定走文本提取还是视觉识别）、content（base64，可带 data URI 前缀）。</p>
 */
@RestController
@RequestMapping("/api/ai/document")
@RequiredArgsConstructor
public class AiDocumentController {

    /** 文档解析服务：文本类走抽取、图片/扫描件走视觉识别，结果落库返回 documentId */
    private final AiDocumentParseService parseService;

    /** 接收上传内容并解析。POST /api/ai/document/parse。 */
    @PostMapping("/parse")
    public R<Map<String, Object>> parse(@RequestBody Map<String, Object> request, // 请求体 JSON：fileName 文件名、content 文件内容（base64）
                                        @RequestHeader("X-User-Id") Long userId) {
        // request 是请求体里的 JSON，转成 Map；userId 从请求头 X-User-Id 取出
        // parse 的两个参数：谁在解析、解析什么。R.ok 把结果包成统一的成功响应
        return R.ok(parseService.parse(userId, request));
    }
}
