package com.oacloud.api.system; // Feign Client接口所在包：api模块的system子包（api模块专门放跨服务调用接口定义，provider和consumer都依赖它）

import com.oacloud.common.result.R;               // R<T>: 通用响应包装类，所有后端接口统一返回格式（code状态码、msg消息、data数据）
import org.springframework.cloud.openfeign.FeignClient; // @FeignClient: Spring Cloud OpenFeign注解，将该接口注册为Feign远程调用客户端代理
import org.springframework.web.bind.annotation.PostMapping; // @PostMapping: Spring MVC注解，映射HTTP POST请求路径
import org.springframework.web.bind.annotation.RequestBody; // @RequestBody: Spring MVC注解，将请求体反序列化为方法参数（JSON→Java对象）
import org.springframework.web.bind.annotation.RequestHeader; // @RequestHeader: Spring MVC注解，从HTTP请求头中取值注入方法参数

import java.util.Map;                              // Map<K,V>: Java键值对集合接口，这里用来传递灵活的参数（调用方和被调用方用Map达成松耦合）

/**
 * 工资条 Feign 接口。
 *
 * <p>只开放"追加一条工资项"这一个方法：提成、奖金这类跨模块的钱都从外部系统推进来，
 * 而不是让薪资服务反过来查业务库——薪资不依赖研发域，方向单一，谁产生钱谁推送。</p>
 *
 * <p>参数中的 {@code bizKey} 是幂等键，工资条服务按它唯一索引去重，
 * 网络重试或重复点"发放"都不会重复加钱。</p>
 */
/* ====== FeignClient注解：声明一个远程服务调用代理 ====== */
/*
 * contextId 必须显式指定：SystemClient 已经占用了 name = "oa-cloud-system"，
 * Feign 4.x 默认拿 name 当 contextId，两个接口会抢同一个
 * "oa-cloud-system.FeignClientSpecification" bean，导致服务启动直接失败。
 */
@FeignClient(name = "oa-cloud-system", contextId = "payslipClient", path = "/system") // @FeignClient: 声明Feign远程调用客户端
                                                                                     // name = "oa-cloud-system": 目标服务名（Nacos/注册中心里的服务标识，Feign据此做服务发现解析IP:Port）
                                                                                     // contextId = "payslipClient": 同名服务下的客户端区分ID（解决多个FeignClient指向同一服务的Bean冲突）
                                                                                     // path = "/system": 该接口所有方法请求路径的统一前缀（目标服务的context-path）
public interface PayslipClient {

    /**
     * 追加一条提成/奖金类工资项
     *
     * @param params        工资项参数（userId、itemCode、itemName、amount、bizKey 幂等键、绩效月份等）
     * @param internalToken 服务间调用的内部令牌（@RequestHeader 从调用方请求头取出并透传，
     *                      薪资服务用它校验"这是内部微服务调用而非外部请求"）
     * @return 追加结果（成功/重复跳过等信息）
     */
    /* ====== appendCommissionItem: 调用薪资服务内部接口，在指定员工当月工资条上追加一条提成项 ====== */
    @PostMapping("/api/salary/payslip/commission/append")                                  // @PostMapping: 将本方法映射为HTTP POST请求；完整URL = name服务 + path + 本注解的value → POST /system/api/salary/payslip/commission/append
    R<Map<String, Object>> appendCommissionItem(@RequestBody Map<String, Object> params,    // @RequestBody: Spring MVC注解，将HTTP请求体的JSON自动反序列化为Map<String, Object>
                                                @RequestHeader("X-Internal-Token") String internalToken); // @RequestHeader("X-Internal-Token"): 从HTTP请求头中取名为X-Internal-Token的值注入参数
                                                                                            // internalToken: 内部微服务调用令牌，薪资服务内部接口用它做"内网调用"校验（避免被外网直接调走接口发空提成）
}