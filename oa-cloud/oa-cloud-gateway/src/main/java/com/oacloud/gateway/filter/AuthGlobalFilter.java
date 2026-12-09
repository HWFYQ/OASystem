package com.oacloud.gateway.filter;

import com.alibaba.fastjson2.JSON;
import com.oacloud.common.result.R;
import com.oacloud.common.result.ResultCode;
import com.oacloud.common.util.JwtUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 网关全局鉴权过滤器
 *
 * <p>实现 {@link GlobalFilter} 后，所有经过网关的请求都会先进入这里的 filter 方法，
 * 是整个系统的"安检口"：白名单直接放行，其余请求解析 JWT 并把用户信息透传给下游微服务。</p>
 *
 * <p>当前为简化版登录模式：JWT 只做"尽力解析"，解析失败也不拦截，
 * 登录态由前端 localStorage 中的 userInfo 控制。</p>
 */
// @Slf4j：Lombok 注解，自动生成 private static final Logger log 字段，可直接 log.debug(...) 打日志
@Slf4j
// @Component：注册为 Spring Bean，Spring Cloud Gateway 会自动收集所有 GlobalFilter 类型的 Bean 并生效
@Component
public class AuthGlobalFilter implements GlobalFilter, Ordered {

    /** Ant 风格路径匹配器，用于把请求路径和白名单模式（支持 * / ** 通配）做比对 */
    private static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();

    /** 白名单 URL (不经过鉴权) */
    private static final List<String> WHITE_LIST = List.of(
            "/api/system/user/login",
            "/api/system/user/captcha",
            "/api/system/user/register",
            // 通知公告相关公开只读接口
            "/api/notice/notice/public",
            "/api/notice/notice/publics",
            "/api/notice/**/public",
            "/api/notice/**/public*",
            // 兼容前端 HeaderBar 调用的裸路径未读数接口
            "/api/unreadCount",
            "/api/unreadCount/**",
            // 讨论区/笔记 公开只读路径
            "/api/discuss/discuss/public",
            "/api/discuss/**/public",
            // Swagger / OpenAPI 文档
            "/v3/api-docs/**",
            "/swagger-ui/**",
            "/swagger-ui.html",
            "/doc.html",
            "/webjars/**"
    );

    /**
     * 过滤器核心逻辑：对每个请求做白名单判断与用户身份透传。
     *
     * @param exchange 当前请求/响应的上下文对象（WebFlux 响应式模型）
     * @param chain    过滤器链，调用 chain.filter(...) 表示放行并交给下一个过滤器
     * @return Mono<Void> 响应式完成信号；拦截时直接写回错误响应，放行时返回链路结果
     */
    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        // ===== 简化版登录：彻底关闭 JWT 鉴权，所有请求直接放行 =====
        // 不再校验 Authorization、不再返回 TOKEN_MISSING/TOKEN_INVALID(1005/1006)
        // 登录态只看前端 localStorage 里有没有 userInfo，让登录流程"纯数据库比对即可"
        ServerHttpRequest request = exchange.getRequest();
        // 取出本次请求的路径，用于日志与（历史）白名单判断
        String path = request.getURI().getPath();
        log.debug("Gateway request path (鉴权已关闭, 全部放行): {}", path);

        // 尝试从 Header 中解析 userId(兼容部分下游 Controller 需要 X-User-Id 的场景), 解析失败也不拦截
        // 约定前端在 Authorization 头携带 "Bearer <jwt>"，这里去掉前缀取出纯 token
        String token = request.getHeaders().getFirst("Authorization");
        if (token != null && token.startsWith("Bearer ")) {
            token = token.substring(7);
        }
        // request.mutate()：构建请求的"修改副本"（原始请求不可变），用于追加下游需要的 Header
        ServerHttpRequest.Builder mutated = request.mutate();
        if (token != null && !token.isBlank()) {
            try {
                // 校验 JWT 签名与有效期，通过后解出 userId / username
                if (JwtUtil.validateToken(token)) {
                    Long userId = JwtUtil.getUserId(token);
                    String username = JwtUtil.getUsername(token);
                    // 把用户身份写入自定义 Header，下游微服务直接读 X-User-Id / X-User-Name，
                    // 不需要每个服务自己再解析一遍 JWT
                    mutated.header("X-User-Id", String.valueOf(userId));
                    mutated.header("X-User-Name", username);
                }
            } catch (Exception ignore) { /* 解析失败直接忽略, 不拦截 */ }
        }
        // 用改写后的请求（带用户 Header）继续走过滤器链 → 转发到目标微服务
        return chain.filter(exchange.mutate().request(mutated.build()).build());
    }

    /**
     * 向客户端写回统一的错误 JSON（业务码 + 消息），HTTP 状态码保持 200，
     * 由前端根据 R 中的 code 字段判断成败。
     */
    private Mono<Void> writeError(ServerWebExchange exchange, ResultCode resultCode) {
        ServerHttpResponse response = exchange.getResponse();
        // HTTP 层始终返回 200，错误信息放在响应体里，前端统一按业务码处理
        response.setStatusCode(HttpStatus.OK);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        // 构造统一响应体 R{code, msg}
        R<Void> body = R.fail(resultCode);
        // JSON 序列化为 UTF-8 字节，包装成 DataBuffer 写回响应流
        byte[] bytes = JSON.toJSONString(body).getBytes(StandardCharsets.UTF_8);
        DataBuffer buffer = response.bufferFactory().wrap(bytes);
        // writeWith：响应式地把 buffer 写出并结束本次响应
        return response.writeWith(Mono.just(buffer));
    }

    /**
     * 过滤器执行顺序，数值越小越先执行。
     * -100 保证本过滤器先于路由过滤器运行。
     */
    @Override
    public int getOrder() {
        return -100;
    }
}
