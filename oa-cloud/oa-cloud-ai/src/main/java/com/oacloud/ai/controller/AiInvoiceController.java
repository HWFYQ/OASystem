package com.oacloud.ai.controller;

import com.oacloud.ai.service.AiInvoiceService;
import com.oacloud.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 发票识别：识别结果用于自动填充报销单明细。
 * 复用视觉识别权限 {@code ai:vision:recognize}（同为「让 AI 看图」的能力，不另设权限）。
 */
@RestController
@RequestMapping("/api/ai/invoice")
@RequiredArgsConstructor
public class AiInvoiceController {

    /** 发票识别服务：调视觉模型抽字段，并把识别记录与图片落库 */
    private final AiInvoiceService aiInvoiceService;

    /**
     * 识别发票图片，抽出金额、税号等字段，供报销单自动填写。
     * 权限 ai:vision:recognize；请求体键 image（base64 或 data:image 前缀，必填）、fileName（可选，仅用于记录展示）。
     * 返回模型字段 + detail（可直接塞进报销明细行）+ raw/model/durationMs/recordId；会写库（识别记录与图片）。
     * 视觉模型未配置或输出不是 JSON 时抛业务异常，前端提示重试或手填。
     */
    @PostMapping("/recognize")
    public R<Map<String, Object>> recognize(@RequestBody Map<String, Object> request, // 请求体：image 图片内容（base64）、fileName 文件名
                                            @RequestHeader("X-User-Id") Long userId) {
        return R.ok(aiInvoiceService.recognize(userId, request)); // 返回抽取字段、可直接塞进报销明细的 detail 与识别记录编号
    }

    /**
     * 我最近的识别记录，权限 ai:vision:recognize；limit 来自 ?limit=（默认 10，Service 内夹到 1–50）。
     * 返回列表项含 id/file_name/invoice_no/amount/invoice_date/seller/category/item_name；只读，不含图片。
     */
    @GetMapping("/records")
    public R<List<Map<String, Object>>> records(@RequestHeader("X-User-Id") Long userId, // 用户编号来自请求头
                                                @RequestParam(defaultValue = "10") int limit) { // limit 是查询参数 ?limit=，默认 10
        // limit 是查询参数 ?limit=，没传时默认只取最近 10 条
        return R.ok(aiInvoiceService.myRecords(userId, limit));
    }

    /**
     * 回看某次识别的发票图片，权限 ai:vision:recognize；{id} 是识别记录编号。
     * 返回该记录的图片与发票字段；只读，记录不存在或不属于本人时 Service 抛“记录不存在或无权访问”。
     */
    @GetMapping("/records/{id}/image")
    public R<Map<String, Object>> recordImage(@RequestHeader("X-User-Id") Long userId, // 用户编号来自请求头
                                              @PathVariable Long id) { // id 是路径上的识别记录编号
        return R.ok(aiInvoiceService.recordImage(userId, id)); // 返回图片与发票字段，记录不属于本人时 Service 抛异常
    }
}
