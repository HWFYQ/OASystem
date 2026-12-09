package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.rdm.service.RdmDeployService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 外部事件入口：Git 平台 / CI 推过来的事件。
 *
 * <p>刻意不做权限校验——调用方是外部系统，不是登录用户。但每一条都会落到
 * rdm_webhook_event，识别不了仓库也记为「已忽略」并写明原因，绝不静默丢弃。</p>
 *
 * <p>用途：在项目设置里把
 * <code>/api/rdm/webhook/gitee</code>（或 github / gitea）配成仓库的 Webhook 地址，
 * 事后就能在系统里看到"到底有没有推过来、推了什么"。</p>
 *
 * <p>注意：这里只做留痕，不自动同步提交——提交同步走 /api/rdm/git/commits/sync，
 * 免得外部一有动静就写业务数据。</p>
 */
@Tag(name = "研发-外部事件")
@RestController
@RequestMapping("/api/rdm/webhook")
@RequiredArgsConstructor
public class RdmWebhookController {

    private final RdmDeployService deployService;

    @Operation(summary = "接收外部事件（Gitee / GitHub / Gitea），无需登录")
    @PostMapping(value = "/{source}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public R<Map<String, Object>> receive(@PathVariable String source,
                                          @RequestBody(required = false) String payload,
                                          @RequestHeader(value = "X-Gitee-Event", required = false) String giteeEvent,
                                          @RequestHeader(value = "X-GitHub-Event", required = false) String githubEvent,
                                          @RequestHeader(value = "X-GitHub-Delivery", required = false) String githubDelivery,
                                          @RequestHeader(value = "X-GitHub-Delivery-ID", required = false) String githubDeliveryId) {
        String raw = firstNonBlank(giteeEvent, githubEvent);
        String type = normalizeEvent(raw);
        String delivery = firstNonBlank(githubDelivery, githubDeliveryId);
        Long id = deployService.receive(source.toUpperCase(), type, payload, delivery);
        return R.ok(Map.of("eventId", id, "eventType", type));
    }

    /** 不同平台的事件名不一样，统一成本系统口径 */
    private String normalizeEvent(String raw) {
        if (raw == null || raw.isBlank()) return "UNKNOWN";
        String v = raw.toLowerCase();
        if (v.contains("tag")) return "TAG";
        if (v.contains("push")) return "PUSH";
        if (v.contains("merge_request") || v.contains("pull_request")) return "MR";
        if (v.contains("issue")) return "ISSUE";
        if (v.contains("release")) return "TAG";
        return v.toUpperCase();
    }

    private String firstNonBlank(String... vals) {
        for (String v : vals) {
            if (v != null && !v.isBlank()) return v;
        }
        return null;
    }
}
