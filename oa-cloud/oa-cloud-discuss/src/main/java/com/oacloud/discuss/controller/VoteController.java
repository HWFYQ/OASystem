package com.oacloud.discuss.controller;

import com.oacloud.common.result.R;
import com.oacloud.discuss.service.VoteService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 投票 Controller - 适配新精简表
 * 路径保持 /api/vote 不变
 */
// @Tag：Swagger 接口分组标签
@Tag(name = "投票管理", description = "投票查询、新增、删除、提交投票")
// @RestController：返回 JSON；@RequestMapping 支持两个前缀（兼容旧路径）
@RestController
@RequestMapping({"/api/vote", "/api/discuss/vote"})
// @RequiredArgsConstructor：为 final 字段生成构造器注入
@RequiredArgsConstructor
public class VoteController {

    /** 投票业务接口 */
    private final VoteService voteService;

    @Operation(summary = "获取讨论下的投票信息")
    @GetMapping("/discuss/{discussId}")
    public R<List<Map<String, Object>>> getByDiscussId(@PathVariable Long discussId) {
        return R.ok(voteService.getVoteByDiscussId(discussId));
    }

    @Operation(summary = "获取讨论下的投票展示结构（标题/是否多选/总票数/我投过的选项）")
    @GetMapping("/view/{discussId}")
    public R<Map<String, Object>> getView(@PathVariable Long discussId,
                                          @RequestParam(required = false) Long userId) {
        return R.ok(voteService.getVoteView(discussId, userId));
    }

    @Operation(summary = "新增投票标题")
    @PostMapping("/title")
    public R<Void> addTitle(@RequestParam Long discussId,
                            @RequestParam String title,
                            @RequestParam(defaultValue = "1") Integer onevote) {
        return voteService.addVoteTitle(discussId, title, onevote) ? R.ok() : R.fail("新增投票标题失败");
    }

    @Operation(summary = "新增投票选项")
    @PostMapping("/option")
    public R<Void> addOption(@RequestParam Long titleId,
                             @RequestParam String voteContent,
                             @RequestParam(required = false) String voteColor) {
        return voteService.addVoteOption(titleId, voteContent, voteColor) ? R.ok() : R.fail("新增投票选项失败");
    }

    @Operation(summary = "删除某讨论下的投票")
    @DeleteMapping("/discuss/{discussId}")
    public R<Void> deleteByDiscussId(@PathVariable Long discussId) {
        return voteService.deleteVoteByDiscussId(discussId) ? R.ok() : R.fail("删除投票失败");
    }

    /**
     * 提交投票：单选传一个选项ID，多选传列表；计票与去重由 Service 处理
     */
    @Operation(summary = "提交投票")
    @PostMapping("/submit")
    public R<Map<String, Object>> submit(@RequestParam Long userId,
                                         @RequestParam Long discussId,
                                         @RequestParam List<Long> voteIds) {
        return R.ok(voteService.submitVote(userId, discussId, voteIds));
    }

    @Operation(summary = "查询用户在某讨论的投票记录")
    @GetMapping("/record")
    public R<List<Map<String, Object>>> getUserRecord(@RequestParam Long userId,
                                                      @RequestParam Long discussId) {
        return R.ok(voteService.getUserVoteRecord(userId, discussId));
    }

    // ======== 兼容层：前端 api/discuss.js 旧路径 / 旧参数双兼容 ========
    @Operation(summary = "[兼容]获取讨论下的投票信息(前端旧路径 /api/vote/get?discussId=)")
    @GetMapping({"/get", "/discuss/get"})
    public R<List<Map<String, Object>>> getByDiscussIdCompat(@RequestParam Long discussId) {
        return R.ok(voteService.getVoteByDiscussId(discussId));
    }

    @Operation(summary = "[兼容]查询投票记录(前端旧路径 /api/vote/records?titleId=)")
    @GetMapping("/records")
    public R<List<Map<String, Object>>> getRecordsCompat(@RequestParam(required = false) Long titleId,
                                                         @RequestParam(required = false) Long discussId,
                                                         @RequestParam(required = false) Long userId) {
        if (discussId != null) {
            return R.ok(voteService.getVoteByDiscussId(discussId));
        }
        return R.ok(java.util.Collections.emptyList());
    }

    @Operation(summary = "[兼容]提交投票(接收JSON body，同时支持optionIds/voteIds字段名)")
    @PostMapping({"/submit/json", "/submitBody"})
    public R<Map<String, Object>> submitBody(@RequestBody java.util.Map<String, Object> body) {
        Long userId = body.get("userId") != null ? Long.valueOf(body.get("userId").toString()) : null;
        Long discussId = body.get("discussId") != null ? Long.valueOf(body.get("discussId").toString()) : null;
        java.util.List<Long> voteIds = new java.util.ArrayList<>();
        Object opt = body.get("optionIds") != null ? body.get("optionIds") : body.get("voteIds");
        if (opt instanceof java.util.List<?> list) {
            list.forEach(o -> { if (o != null) voteIds.add(Long.valueOf(o.toString())); });
        }
        if (userId == null || discussId == null || voteIds.isEmpty()) {
            return R.fail("参数不完整");
        }
        return R.ok(voteService.submitVote(userId, discussId, voteIds));
    }
}
