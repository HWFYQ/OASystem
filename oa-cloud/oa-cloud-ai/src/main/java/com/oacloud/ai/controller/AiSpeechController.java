package com.oacloud.ai.controller;

import com.oacloud.ai.service.AiSpeechService;
import com.oacloud.common.result.R;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * AI 语音转写（ASR）
 *
 * 权限：ai:speech:transcribe（使用）、system:ai:manage（配置）
 */
@Tag(name = "AI 语音转写", description = "音频转文字，语音模型独立配置")
@RestController
@RequestMapping("/api/ai/speech")
@RequiredArgsConstructor
public class AiSpeechController {

    /** 语音转写服务：调独立的语音模型配置，音频不落库 */
    private final AiSpeechService aiSpeechService;

    /**
     * 需 ai:speech:transcribe；音频走 base64，解码后限 10MB，格式限 wav/mp3/m4a/mp4/webm/ogg/flac/aac。
     * 返回 text 识别文本、model 实际模型、language 语言、durationMs 耗时、audioBytes 音频大小。
     */
    @Operation(summary = "语音转文字（音频以 base64 传入，不落库）")
    @PostMapping("/transcribe")
    public R<Map<String, Object>> transcribe(@RequestBody Map<String, Object> params, // 请求体：audio 音频（base64）、可选 language 语言
                                             @RequestHeader("X-User-Id") Long userId) {
        // params 里是 base64 音频；转写结果不写入数据库
        return R.ok(aiSpeechService.transcribe(userId, params));
    }

    /** 需 system:ai:manage；只读现有配置，给后台表单回显用。 */
    @Operation(summary = "语音模型配置")
    @GetMapping("/admin/config")
    public R<Map<String, Object>> config(@RequestHeader("X-User-Id") Long userId) {
        return R.ok(aiSpeechService.getConfig(userId)); // 返回脱敏后的配置，给后台表单回显
    }

    /** 需 system:ai:manage；写库覆盖语音模型配置，之后所有转写都用新配置。 */
    @Operation(summary = "保存语音模型配置")
    @PutMapping("/admin/config")
    public R<Map<String, Object>> saveConfig(@RequestBody Map<String, Object> params, // 请求体：要改的配置项，用户编号来自请求头
                                             @RequestHeader("X-User-Id") Long userId) {
        // 可传键：enabled、baseUrl、model、apiKey；baseUrl/model 不传保持原值，apiKey 留空表示沿用旧密钥
        return R.ok(aiSpeechService.saveConfig(userId, params));
    }

    /** 需 system:ai:manage；只做一次探测，验证地址/密钥/模型名是否可用，不写库。 */
    @Operation(summary = "语音模型连接测试")
    @PostMapping("/admin/test")
    public R<Map<String, Object>> test(@RequestHeader("X-User-Id") Long userId) { // 没有请求体：用已保存的配置探测一次
        return R.ok(aiSpeechService.test(userId)); // 返回探测结果（是否可用、耗时），不写库
    }
}
