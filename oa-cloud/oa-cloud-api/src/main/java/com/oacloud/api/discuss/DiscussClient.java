package com.oacloud.api.discuss;

import com.oacloud.common.result.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.List;
import java.util.Map;

/**
 * 讨论服务 Feign 接口
 *
 * <p>供其它微服务读取讨论区公开内容（如工作台聚合展示最新讨论）。</p>
 */
// @FeignClient：声明式远程调用客户端
//   name = 目标服务名 oa-cloud-discuss（Nacos 服务发现）
//   path = 目标服务 context-path /discuss
@FeignClient(name = "oa-cloud-discuss", path = "/discuss")
public interface DiscussClient {

    /**
     * 获取讨论列表
     *
     * @return 公开讨论帖列表
     */
    @GetMapping("/api/discuss/list")
    R<List<Map<String, Object>>> getDiscussList();
}
