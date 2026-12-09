package com.oacloud.api.notice;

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
 * 通知公告服务 Feign 接口
 *
 * <p>供其它微服务查询/发布通知公告（如流程审批结果自动发公告提醒）。</p>
 */
// @FeignClient：声明式远程调用客户端
//   name = 目标服务名 oa-cloud-notice（Nacos 服务发现）
//   path = 目标服务 context-path /notice
@FeignClient(name = "oa-cloud-notice", path = "/notice")
public interface NoticeClient {

    /**
     * 获取通知列表
     *
     * @param userId 用户ID，可为空（required=false 表示该参数可不传）
     * @param typeId 通知类型ID，可为空（不传则查全部类型）
     */
    @GetMapping("/api/notice/list")
    R<List<Map<String, Object>>> getNoticeList(@RequestParam(value = "userId", required = false) Long userId,
                                               @RequestParam(value = "type", required = false) Long typeId);

    /**
     * 获取通知详情
     */
    @GetMapping("/api/notice/{id}")
    R<Map<String, Object>> getNoticeDetail(@PathVariable("id") Long id);

    /**
     * 发布通知（服务内部调用，发布人需具备 notice:publish 权限）
     *
     * @param requesterId 发布人用户ID（@RequestHeader 显式写入 X-User-Id，
     *                    供下游做权限校验；Feign 不会自动透传请求头）
     */
    @PostMapping("/api/notice/create")
    R<Void> publishNotice(@RequestHeader("X-User-Id") Long requesterId,
                          @RequestBody Map<String, Object> params);

    /**
     * 系统内部定向通知（催办、告警等业务消息）。
     *
     * <p>与普通公告发布的差别：不要求发布人具备 notice:publish 权限——
     * 催办发起人是普通员工，Agent 自动催办用的是系统账号，都不该被公告权限卡住。
     * 下游固定 content_type='notice' 并把 noticeType 写入 extra，前端据此渲染标签。</p>
     */
    @PostMapping("/api/notice/internal/publish")
    R<Void> publishSystemNotice(@RequestHeader("X-User-Id") Long requesterId,
                                @RequestBody Map<String, Object> params);
}
