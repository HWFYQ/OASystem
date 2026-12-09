package com.oacloud.ai.controller;

import com.oacloud.ai.service.AiTaskNotificationService;
import com.oacloud.common.result.R;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

/** 任务通知接口。类上的路径是前缀，下面每个方法再拼自己的子路径。 */
@RestController
@RequestMapping("/api/ai/task-notifications")
@RequiredArgsConstructor
public class AiTaskNotificationController {
    /** 通知服务：定时任务跑完后的站内通知（列表、未读数、标已读） */
    private final AiTaskNotificationService service;

    /**
     * 我的任务通知分页列表，权限 ai:chat；page 来自 ?page=（默认第 1 页，每页 20 条）。
     * 返回 {items:[{id,title,status,createTime}], unread:未读数, total:总条数}；只读，不写库。
     */
    @GetMapping public R<Map<String, Object>> list(@RequestHeader("X-User-Id") Long userId,
                                                  @RequestParam(defaultValue = "1") int page) {
        // userId 来自请求头，page 来自查询参数 ?page=
        return R.ok(service.list(userId, page));
    }

    /** 未读条数。权限 ai:chat；无参数；返回 R.ok(未读数) 单个数字，只读不写库，供顶栏红点轮询。 */
    @GetMapping("/unread") public R<Long> unread(@RequestHeader("X-User-Id") Long userId) {
        return R.ok(service.unread(userId)); // 只返回一个数字：未读条数，供顶栏红点轮询
    }

    /**
     * 标记单条已读，权限 ai:chat；{id} 是通知编号，userId 取自请求头。
     * 会写库（UPDATE 本人该条已读），返回 R.ok() 且 data 为 null；非本人记录不更新。
     */
    @PutMapping("/{id}/read") public R<Void> read(@RequestHeader("X-User-Id") Long userId, @PathVariable Long id) {
        service.read(userId, id); // 只更新本人的这一条，别人的记录不会被动到
        return R.ok(); // 成功响应，data 为 null
    }

    /** 全部标为已读，权限 ai:chat；会写库（本人未读批量置已读），传 null 表示不限某一条；返回 R.ok()（data 为 null）。 */
    @PutMapping("/read-all") public R<Void> readAll(@RequestHeader("X-User-Id") Long userId) {
        service.read(userId, null); // 传 null 表示不限定某一条，把本人未读全部置为已读
        return R.ok(); // 成功响应，data 为 null
    }
}
