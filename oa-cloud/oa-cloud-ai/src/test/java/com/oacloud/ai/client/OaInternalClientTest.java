package com.oacloud.ai.client;

import com.oacloud.ai.config.OaServiceProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

/** 用 JDK 自带 HttpServer 起一个假 OA 服务，验证定时邮件收件人搜索：前缀要整体 URL 编码，身份只透传发起人自己。 */
class OaInternalClientTest {
    @Test void recipientSearchEncodesPrefixAndPropagatesOnlyTheRequestingIdentity() throws Exception {
        var query = new AtomicReference<String>();
        var identity = new AtomicReference<String>();
        // 端口传 0 让系统分配空闲端口，避免和开发机上已占用的端口撞车
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/mail/scheduled/recipients", exchange -> {
            query.set(exchange.getRequestURI().getRawQuery());
            identity.set(exchange.getRequestHeaders().getFirst("X-User-Id"));
            byte[] response = "{\"code\":200,\"data\":[{\"address\":\"liwei@example.com\",\"name\":\"Li Wei\"}]}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            try (var body = exchange.getResponseBody()) { body.write(response); }
        });
        server.start();
        try {
            var properties = new OaServiceProperties();
            properties.setMailUrl("http://127.0.0.1:" + server.getAddress().getPort());
            // 故意放 + % & ? 这些 URL 保留字符，验证前缀是被整体编码，而不是直接拼进 query
            String prefix = "liw+tag%_!&?";
            var result = new OaInternalClient(properties).scheduledMailRecipients(7L, prefix);
            assertEquals(1, result.size());
            assertEquals("liwei@example.com", result.get(0).get("address"));
            // X-User-Id 只能是发起人自己，不能拿这个接口去查别人的通讯录
            assertEquals("7", identity.get());
            // 原始 query 只能有 1 个参数；前缀里的 & 若没编码，这里会裂成多段
            assertEquals(1, query.get().split("&").length);
            // 解码后要和原文完全一致，说明中文和特殊字符只编码了一次
            assertEquals("prefix=" + prefix, URLDecoder.decode(query.get(), StandardCharsets.UTF_8));
        } finally { server.stop(0); }
    }
}
