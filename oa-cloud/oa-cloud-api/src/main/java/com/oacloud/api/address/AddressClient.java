package com.oacloud.api.address;

import com.oacloud.common.result.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Map;

/**
 * 通讯录服务 Feign 接口
 *
 * <p>供其它微服务查询公司/部门/联系人信息，走 oa-cloud-address 的服务端接口。</p>
 */
// @FeignClient：声明式远程调用客户端
//   name = 目标服务名 oa-cloud-address（Nacos 服务发现）
//   path = 目标服务 context-path /address
@FeignClient(name = "oa-cloud-address", path = "/address")
public interface AddressClient {

    /**
     * 获取通讯录列表
     *
     * @param userId 当前用户ID（@RequestParam 绑定为查询参数，用于数据权限过滤）
     * @return 公司/部门/联系人列表
     */
    @GetMapping("/api/address/list")
    R<List<Map<String, Object>>> getAddressList(@RequestParam("userId") Long userId);
}
