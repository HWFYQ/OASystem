package com.oacloud.api.process;

import com.oacloud.common.result.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Map;

/**
 * 流程审批服务 Feign 接口
 *
 * <p>其他微服务（如业务单据 biz、研发交付）通过本接口调用 oa-cloud-process，
 * 实现跨模块发起审批、推进审批节点等能力。</p>
 */
// @FeignClient：声明式远程调用客户端
//   name = 目标服务名 oa-cloud-process（Nacos 服务发现 + 客户端负载均衡）
//   path = 目标服务 context-path /process，方法路径会拼在其后
@FeignClient(name = "oa-cloud-process", path = "/process")
public interface ProcessClient {

    /**
     * 创建流程
     *
     * @param params 流程参数（typeId 流程类型、userId 发起人、formData 表单数据等）
     * @return 新建流程的 processId 等信息
     */
    @PostMapping("/api/process")
    R<Map<String, Object>> createProcess(@RequestBody Map<String, Object> params);

    /**
     * 审批流程（审批人身份由下游服务从请求上下文中解析）
     */
    @PostMapping("/api/process/{processId}/review")
    R<Void> reviewProcess(@PathVariable("processId") Long processId,
                          @RequestBody Map<String, Object> params);

    /**
     * 以指定身份审批流程。流程服务从 X-User-Id 取审批人做权限校验（process:review），
     * 服务间 Feign 调用不会自动透传请求头，业务方须显式带上审批人身份。
     *
     * @param reviewerId 审批人用户ID（通过 @RequestHeader 显式写入 X-User-Id 请求头）
     */
    @PostMapping("/api/process/{processId}/review")
    R<Void> reviewProcessAs(@RequestHeader("X-User-Id") Long reviewerId,
                            @PathVariable("processId") Long processId,
                            @RequestBody Map<String, Object> params);

    /**
     * 获取我发起的流程
     */
    @GetMapping("/api/process/myStarted")
    R<List<Map<String, Object>>> getMyStartedProcesses(@RequestParam("userId") Long userId);

    /**
     * 获取待我审批的流程
     */
    @GetMapping("/api/process/myTodo")
    R<List<Map<String, Object>>> getMyTodoProcesses(@RequestParam("userId") Long userId);

    /**
     * 业务单据发起审批（单据总线入口，单据类型注册在 aoa_biz_form_meta）。
     * <p>入参：bizType / bizId / projectId / userId / title / amount / formData。</p>
     */
    @PostMapping("/api/process/biz/start")
    R<Map<String, Object>> startBizProcess(@RequestBody Map<String, Object> params);
}
