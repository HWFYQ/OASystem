package com.oacloud.api.task;

import com.oacloud.common.result.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Map;

/**
 * 任务服务 Feign 接口
 *
 * <p>供其它微服务查询用户的任务数据（如工作台展示"我发布的/我接收的任务"）。</p>
 */
// @FeignClient：声明式远程调用客户端
//   name = 目标服务名 oa-cloud-task（Nacos 服务发现）
//   path = 目标服务 context-path /task
@FeignClient(name = "oa-cloud-task", path = "/task")
public interface TaskClient {

    /**
     * 获取我发布的任务
     */
    @GetMapping("/api/task/myPublished")
    R<List<Map<String, Object>>> getMyPublishedTasks(@RequestParam("userId") Long userId);

    /**
     * 获取我接收的任务
     *
     * @param tab 页签过滤条件，可为空（required=false，如"待办/已完成"）
     */
    @GetMapping("/api/task/myReceived")
    R<List<Map<String, Object>>> getMyReceivedTasks(@RequestParam("userId") Long userId,
                                                    @RequestParam(value = "tab", required = false) String tab);
}
