package com.oacloud.discuss.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import com.oacloud.discuss.entity.Discuss;
import com.oacloud.discuss.service.DiscussService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 讨论 Controller - 适配新精简表
 * 路径保持 /api/discuss 不变
 */
// @Tag：Swagger 接口分组标签
@Tag(name = "讨论管理", description = "讨论列表、详情、新增、删除、置顶、点赞")
// @RestController：返回 JSON；@RequestMapping 支持两个前缀（兼容旧路径 /api/discuss/discuss）
@RestController
@RequestMapping({"/api/discuss", "/api/discuss/discuss"})
// @RequiredArgsConstructor：为 final 字段生成构造器注入
@RequiredArgsConstructor
public class DiscussController {

    /** 讨论业务接口 */
    private final DiscussService discussService;

    @Operation(summary = "分页查询讨论列表")
    @GetMapping("/page")
    public R<PageResult<Map<String, Object>>> page(@RequestParam(defaultValue = "1") Long current,
                                                   @RequestParam(defaultValue = "10") Long size,
                                                   @RequestParam(required = false) String keyword,
                                                   @RequestParam(required = false) Long typeId,
                                                   @RequestParam(required = false) Long publisherId,
                                                   @RequestParam(required = false) Long userId) {
        Page<Discuss> page = new Page<>(current, size);
        // publisherId 只用于「按发布人过滤」，不再拿 userId 顶替（否则只能看到自己发的讨论）
        // userId 作为当前查看者，供后端计算「我是否点过赞」
        return R.ok(discussService.getDiscussPage(page, keyword, typeId, publisherId, userId));
    }

    @Operation(summary = "获取讨论列表（Feign使用）")
    @GetMapping("/list")
    public R<List<Map<String, Object>>> list(@RequestParam(required = false) Long publisherId,
                                             @RequestParam(required = false) Long userId) {
        return R.ok(discussService.getDiscussList(publisherId != null ? publisherId : userId));
    }

    @Operation(summary = "获取讨论详情")
    @GetMapping("/{id}")
    public R<Map<String, Object>> detail(@PathVariable("id") Long discussId,
                                         @RequestParam(required = false) Long userId) {
        return R.ok(discussService.getDiscussDetail(discussId, userId));
    }

    @Operation(summary = "讨论字典（类型等，取 aoa_dict）")
    @GetMapping("/dict/{model}")
    public R<List<Map<String, Object>>> dict(@PathVariable String model) {
        return R.ok(discussService.getDict(model));
    }

    /**
     * 新增讨论：@Valid 触发实体上的校验注解，校验失败由全局异常处理器返回 400
     */
    @Operation(summary = "新增讨论")
    @PostMapping({"", "/", "/create"})
    public R<Void> add(@Valid @RequestBody Discuss discuss) {
        return discussService.addDiscuss(discuss) ? R.ok() : R.fail("新增讨论失败");
    }

    @Operation(summary = "更新讨论")
    @PutMapping({"", "/", "/update"})
    public R<Void> update(@Valid @RequestBody Discuss discuss) {
        return discussService.updateDiscuss(discuss) ? R.ok() : R.fail("更新讨论失败");
    }

    @Operation(summary = "删除讨论")
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable("id") Long discussId) {
        return discussService.deleteDiscuss(discussId) ? R.ok() : R.fail("删除讨论失败");
    }

    @Operation(summary = "设置置顶/取消置顶")
    @PutMapping("/{id}/top")
    public R<Void> setTop(@PathVariable("id") Long discussId,
                          @RequestParam(defaultValue = "1") Integer top) {
        return discussService.setTop(discussId, top) ? R.ok() : R.fail("设置置顶失败");
    }

    /**
     * 点赞讨论：幂等切换（再点一次取消点赞），返回最新点赞数与是否已赞
     */
    @Operation(summary = "点赞讨论")
    @PostMapping("/{id}/love")
    public R<Map<String, Object>> love(@PathVariable("id") Long discussId,
                                       @RequestParam Long userId) {
        return R.ok(discussService.loveDiscuss(discussId, userId));
    }

    @Operation(summary = "获取讨论点赞数")
    @GetMapping("/{id}/loveCount")
    public R<Integer> loveCount(@PathVariable("id") Long discussId) {
        return R.ok(discussService.getLoveCount(discussId));
    }
}
