package com.oacloud.ai.controller;

import com.oacloud.ai.service.AiVisionService;
import com.oacloud.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * AI 图像识别：视觉模型单独配置（文本对话模型不支持图片输入）。
 * 识别需 {@code ai:vision:recognize}，保存配置与连接测试需 {@code system:ai:manage}，
 * 读取配置无需管理权限（普通用户也需要知道模型是否就绪）。
 */
@RestController
@RequestMapping("/api/ai/vision")
@RequiredArgsConstructor
public class AiVisionController {

    /** 视觉服务：模型配置读写与图片识别 */
    private final AiVisionService aiVisionService;

    /** 读取视觉模型配置，无权限码；返回 {enabled,baseUrl,model,maxImageMb,apiKeyConfigured,apiKeyHint,ready}，密钥脱敏；只读不写库。 */
    @GetMapping("/config")
    public R<Map<String, Object>> config(@RequestHeader("X-User-Id") Long userId) { // 无权限码：普通用户也要知道模型是否就绪
        return R.ok(aiVisionService.getConfig(userId)); // 返回地址、模型名、是否已配置密钥，密钥本身脱敏不返回
    }

    /**
     * 保存视觉模型的地址、密钥和模型名：需 system:ai:manage；请求体键 enabled/baseUrl/model/apiKey/maxImageMb/clearApiKey。
     * 会写库（aoa_ai_setting），返回 {enabled,baseUrl,model,maxImageMb,ready}；apiKey 传空表示不改。
     */
    @PostMapping("/config")
    public R<Map<String, Object>> saveConfig(@RequestBody Map<String, Object> request, // 请求体：enabled/baseUrl/model/apiKey 等配置项
                                             @RequestHeader("X-User-Id") Long userId) {
        // request 是请求体 JSON；保存时参数顺序是配置在前、用户在后
        return R.ok(aiVisionService.saveConfig(request, userId));
    }

    /** 连接测试：需 system:ai:manage；请求体可省略，不传时用已保存配置；返回 {ok,message,model,baseUrl,durationMs}，不写库。 */
    @PostMapping("/test")
    public R<Map<String, Object>> test(@RequestBody(required = false) Map<String, Object> request, // 请求体可省略：不传时用已保存的配置去测
                                       @RequestHeader("X-User-Id") Long userId) {
        // required = false：请求体可以不传，这时 request 为 null，服务里改用已保存的配置
        return R.ok(aiVisionService.test(userId, request));
    }

    /**
     * 识别一张图片：需 ai:vision:recognize；请求体键 image（base64 或 data:image 前缀）、prompt（识别要求，≤1000 字）。
     * 返回 {content,model,durationMs}；不写库，模型未配置或图片超限时 Service 抛业务异常。
     */
    @PostMapping("/recognize")
    public R<Map<String, Object>> recognize(@RequestBody Map<String, Object> request, // 请求体：image 图片内容、prompt 识别要求
                                            @RequestHeader("X-User-Id") Long userId) {
        return R.ok(aiVisionService.recognize(userId, request)); // 返回识别文本、实际模型与耗时，不写库
    }
}
