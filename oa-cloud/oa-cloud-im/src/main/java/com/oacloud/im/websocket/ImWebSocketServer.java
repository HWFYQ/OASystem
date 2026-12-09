package com.oacloud.im.websocket;

import com.alibaba.fastjson2.JSON;
import com.oacloud.im.vo.MessageVO;
import jakarta.websocket.*;
import jakarta.websocket.server.PathParam;
import jakarta.websocket.server.ServerEndpoint;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * IM WebSocket 实时推送端点
 *
 * <p>前端连接 ws://host/im/ws/{userId} 后，服务端即可向其推送新消息。
 * 在线连接注册在静态 ConcurrentHashMap（userId -> Session）里，
 * 广播消息时遍历所有在线连接发送，未命中连接的用户下次打开会话时靠未读数拉取补偿。</p>
 */
// @Slf4j：Lombok 生成 log 日志对象
@Slf4j
// @Component：交给 Spring 管理（配合 ServerEndpointExporter 完成端点注册）
@Component
// @ServerEndpoint：JSR-356 WebSocket 端点声明，{userId} 为路径参数
@ServerEndpoint("/ws/{userId}")
public class ImWebSocketServer {

    /** 在线连接注册表：userId -> WebSocket 会话（ConcurrentHashMap 保证并发安全） */
    private static final Map<Long, Session> SESSION_MAP = new ConcurrentHashMap<>();

    /** 连接建立回调：把用户会话注册进在线表 */
    @OnOpen
    public void onOpen(Session session, @PathParam("userId") Long userId) {
        SESSION_MAP.put(userId, session);
        log.info("WebSocket open userId={}, online={}", userId, SESSION_MAP.size());
    }

    /** 连接关闭回调：从在线表移除 */
    @OnClose
    public void onClose(Session session, @PathParam("userId") Long userId) {
        SESSION_MAP.remove(userId);
        log.info("WebSocket close userId={}, online={}", userId, SESSION_MAP.size());
    }

    /** 连接异常回调：同样移除连接，防止残留失效 Session */
    @OnError
    public void onError(Session session, @PathParam("userId") Long userId, Throwable error) {
        SESSION_MAP.remove(userId);
        log.error("WebSocket error userId={}", userId, error);
    }

    /** 收到客户端消息回调：仅处理心跳 ping（业务消息走 HTTP 接口发送） */
    @OnMessage
    public void onMessage(String message, Session session, @PathParam("userId") Long userId) {
        // 心跳处理
        if ("ping".equals(message)) {
            sendText(session, "pong");
        }
    }

    /** 向单个会话发送文本（会话已关闭则跳过，IO 异常仅记日志不向上抛） */
    private static void sendText(Session session, String text) {
        if (session == null || !session.isOpen()) return;
        try {
            session.getBasicRemote().sendText(text);
        } catch (IOException e) {
            log.error("WebSocket send error", e);
        }
    }

    /**
     * 向所有在线连接广播新消息（当前简化为全量广播，前端按 conversationId 过滤）。
     */
    public static void broadcastMessage(Long conversationId, MessageVO message) {
        // 组装统一推送帧：type=标识消息类型、conversationId=便于前端路由、data=消息体
        String payload = JSON.toJSONString(Map.of(
                "type", "message",
                "conversationId", conversationId,
                "data", message
        ));
        // 发送给在线成员即可；非在线用户下次拉取未读
        SESSION_MAP.values().forEach(s -> sendText(s, payload));
    }

    /** 向指定用户推送系统通知（不在线则忽略） */
    public static void sendNotice(Long userId, Object notice) {
        Session session = SESSION_MAP.get(userId);
        if (session == null || !session.isOpen()) return;
        sendText(session, JSON.toJSONString(notice));
    }

    /** 判断用户是否在线（Session 存在且连接打开） */
    public static boolean isOnline(Long userId) {
        Session session = SESSION_MAP.get(userId);
        return session != null && session.isOpen();
    }
}
