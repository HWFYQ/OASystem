package com.oacloud.discuss.controller;

import com.oacloud.common.result.R;
import com.oacloud.discuss.service.ReplyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 回复和评论 Controller - 适配新精简表
 * 路径保持 /api/reply 不变
 */
// @Tag：Swagger 接口分组标签
@Tag(name = "回复评论管理", description = "回复、评论的增删查和点赞")
// @RestController：返回 JSON；@RequestMapping 支持两个前缀（兼容旧路径）
@RestController
@RequestMapping({"/api/reply", "/api/discuss/reply"})
// @RequiredArgsConstructor：为 final 字段生成构造器注入
@RequiredArgsConstructor
public class ReplyController {

    /** 回复/评论业务接口 */
    private final ReplyService replyService;

    @Operation(summary = "获取某讨论的回复列表（含评论和点赞）")
    @GetMapping("/discuss/{discussId}")
    public R<List<Map<String, Object>>> listByDiscuss(@PathVariable Long discussId,
                                                      @RequestParam(required = false) Long currentUserId) {
        return R.ok(replyService.getReplyByDiscussId(discussId, currentUserId));
    }

    @Operation(summary = "[兼容]获取回复列表（前端路径 /reply/list?discussId=）")
    @GetMapping("/list")
    public R<List<Map<String, Object>>> listByQuery(@RequestParam Long discussId,
                                                    @RequestParam(required = false) Long currentUserId) {
        return listByDiscuss(discussId, currentUserId);
    }

    /**
     * 新增回复：@RequestParam 逐个接收表单/查询参数（replyUser 为被回复人，可空）
     */
    @Operation(summary = "新增回复")
    @PostMapping
    public R<Void> addReply(@RequestParam Long discussId,
                            @RequestParam Long userId,
                            @RequestParam String content,
                            @RequestParam(required = false) Long replyUser) {
        return replyService.addReply(discussId, userId, content, replyUser) ? R.ok() : R.fail("新增回复失败");
    }

    @Operation(summary = "[兼容]新增回复（JSON body 形态：{discussId, replyContent, userId}）")
    @PostMapping("/json")
    public R<Void> addReplyJson(@RequestBody Map<String, Object> body) {
        Long discussId = body.get("discussId") != null ? Long.valueOf(body.get("discussId").toString()) : null;
        Long userId = body.get("userId") != null ? Long.valueOf(body.get("userId").toString()) : null;
        String content = (String) body.getOrDefault("replyContent", body.get("content"));
        Long replyUser = body.get("replyUser") != null ? Long.valueOf(body.get("replyUser").toString()) : null;
        if (discussId == null || userId == null || content == null) return R.fail("参数缺失");
        return replyService.addReply(discussId, userId, content, replyUser) ? R.ok() : R.fail("新增回复失败");
    }

    @Operation(summary = "删除回复")
    @DeleteMapping("/{replyId}")
    public R<Void> deleteReply(@PathVariable Long replyId) {
        return replyService.deleteReply(replyId) ? R.ok() : R.fail("删除回复失败");
    }

    @Operation(summary = "新增评论")
    @PostMapping("/comment")
    public R<Void> addComment(@RequestParam Long replyId,
                              @RequestParam Long commentUserId,
                              @RequestParam String comment) {
        return replyService.addComment(replyId, commentUserId, comment) ? R.ok() : R.fail("新增评论失败");
    }

    @Operation(summary = "[兼容]新增评论（JSON body 形态：{replyId, content, commentUserId, userId}）")
    @PostMapping("/comment/json")
    public R<Void> addCommentJson(@RequestBody Map<String, Object> body) {
        Long replyId = body.get("replyId") != null ? Long.valueOf(body.get("replyId").toString()) : null;
        Long commentUserId = body.get("commentUserId") != null ? Long.valueOf(body.get("commentUserId").toString())
                : (body.get("userId") != null ? Long.valueOf(body.get("userId").toString()) : null);
        String comment = (String) body.get("content");
        if (replyId == null || commentUserId == null || comment == null) return R.fail("参数缺失");
        return replyService.addComment(replyId, commentUserId, comment) ? R.ok() : R.fail("新增评论失败");
    }

    @Operation(summary = "删除评论")
    @DeleteMapping("/comment/{commentId}")
    public R<Void> deleteComment(@PathVariable Long commentId) {
        return replyService.deleteComment(commentId) ? R.ok() : R.fail("删除评论失败");
    }

    @Operation(summary = "点赞回复")
    @PostMapping("/{replyId}/love")
    public R<Map<String, Object>> loveReply(@PathVariable Long replyId,
                                            @RequestParam Long userId) {
        return R.ok(replyService.loveReply(replyId, userId));
    }

    @Operation(summary = "获取回复点赞数")
    @GetMapping("/{replyId}/loveCount")
    public R<Integer> getLoveCount(@PathVariable Long replyId) {
        return R.ok(replyService.getReplyLoveCount(replyId));
    }
}
