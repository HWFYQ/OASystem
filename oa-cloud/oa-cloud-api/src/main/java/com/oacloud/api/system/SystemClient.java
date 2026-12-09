package com.oacloud.api.system;

import com.oacloud.common.result.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Map;

/**
 * 系统服务 Feign 接口
 *
 * <p>声明式的服务间 HTTP 调用客户端：其他微服务（如讨论区、流程服务）注入本接口后，
 * 即可像调用本地方法一样调用 oa-cloud-system 的用户/部门/角色/菜单接口。</p>
 *
 * <p>调用链路：Feign 按服务名从 Nacos 注册中心取 oa-cloud-system 的实例地址，
 * 发起 HTTP 请求，并把响应 JSON 反序列化为方法返回值。</p>
 */
// @FeignClient：声明这是一个 Feign 远程调用客户端
//   name  = 目标微服务在 Nacos 中注册的服务名（用于服务发现与负载均衡）
//   path  = 目标服务的 context-path（对应 oa-cloud-system 的 server.servlet.context-path=/system），
//           所有方法上的路径都会拼在该前缀之后
@FeignClient(name = "oa-cloud-system", path = "/system")
public interface SystemClient {

    /**
     * 根据ID获取用户信息
     *
     * @param id 用户ID（路径参数，由 @PathVariable 绑定到 URL 占位符 {id}）
     * @return 用户信息 Map（含 userName、realName、deptId、positionId 等字段）
     */
    // @GetMapping：映射 HTTP GET 请求；本方法最终请求 GET /system/api/user/{id}
    @GetMapping("/api/user/{id}")
    R<Map<String, Object>> getUserById(@PathVariable("id") Long id);

    /**
     * 根据用户名获取用户信息
     *
     * @param userName 用户名（@RequestParam 绑定为 URL 查询参数 ?userName=xxx）
     */
    @GetMapping("/api/user/byName")
    R<Map<String, Object>> getUserByUserName(@RequestParam("userName") String userName);

    /**
     * 根据部门ID获取部门信息
     */
    @GetMapping("/api/dept/{id}")
    R<Map<String, Object>> getDeptById(@PathVariable("id") Long id);

    /**
     * 根据角色ID获取角色信息
     */
    @GetMapping("/api/role/{id}")
    R<Map<String, Object>> getRoleById(@PathVariable("id") Long id);

    /**
     * 获取用户菜单权限列表
     *
     * @return 该用户可见的菜单树（含菜单名、图标、路由地址、权限码等）
     */
    @GetMapping("/api/user/{userId}/menus")
    R<List<Map<String, Object>>> getUserMenus(@PathVariable("userId") Long userId);

    /**
     * 验证用户登录
     *
     * @param userName   用户名
     * @param password   密码（MD5 加密后的值）
     * @param captchaId  验证码会话ID
     * @param captchaCode 用户输入的验证码
     * @return 登录成功时携带 userId、token 等登录态信息
     */
    @GetMapping("/api/user/login")
    R<Map<String, Object>> login(@RequestParam("userName") String userName,
                                 @RequestParam("password") String password,
                                 @RequestParam("captchaId") String captchaId,
                                 @RequestParam("captchaCode") String captchaCode);
}
