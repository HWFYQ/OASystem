package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.rdm.service.RdmCodeMetricsService;
import com.oacloud.rdm.service.RdmGitService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 代码仓库：只读浏览（分支/提交/文件树/文件内容）+ 源码归档进文件管理。
 */
@RestController
@RequestMapping("/api/rdm/dev/git")
@RequiredArgsConstructor
public class RdmGitController {

    private final RdmGitService service;
    private final RdmCodeMetricsService codeMetricsService;

    /* ---- 仓库配置 ---- */

    @GetMapping("/repos")
    public R<List<Map<String, Object>>> repos(@RequestParam(required = false) Long projectId) {
        return R.ok(service.repos(projectId));
    }

    @PostMapping("/repos")
    public R<Map<String, Object>> saveRepo(@RequestBody Map<String, Object> body,
                                           @RequestHeader("X-User-Id") Long userId) {
        body.put("createBy", userId);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("repoId", service.saveRepo(body));
        return R.ok(res);
    }

    @DeleteMapping("/repos/{id}")
    public R<Void> deleteRepo(@PathVariable Long id) {
        service.deleteRepo(id);
        return R.ok();
    }

    @PostMapping("/repos/{id}/test")
    public R<Map<String, Object>> testRepo(@PathVariable Long id) {
        return R.ok(service.testRepo(id));
    }

    /* ---- 浏览 ---- */

    @GetMapping("/repos/{id}/refs")
    public R<Map<String, Object>> refs(@PathVariable Long id) {
        return R.ok(service.refs(id));
    }

    @GetMapping("/repos/{id}/commits")
    public R<List<Map<String, Object>>> commits(@PathVariable Long id,
                                                @RequestParam(required = false) String ref,
                                                @RequestParam(required = false, defaultValue = "30") Integer limit) {
        return R.ok(service.commits(id, ref, limit == null ? 30 : limit));
    }

    /**
     * 提交分页（读本库，不走 Git）。
     *
     * <p>路径写在 {@code /commits/{sha}} 前面是为了让 Spring 优先精确匹配：
     * 否则 {@code page} 会被当成 sha。作者/关键词/日期都在这层过滤，
     * 前端只负责渲染页码。</p>
     */
    @GetMapping("/repos/{id}/commits/page")
    public R<Map<String, Object>> commitPage(@PathVariable Long id,
                                             @RequestParam(required = false) String author,
                                             @RequestParam(required = false) String keyword,
                                             @RequestParam(required = false) String from,
                                             @RequestParam(required = false) String to,
                                             @RequestParam(required = false, defaultValue = "1") Integer page,
                                             @RequestParam(required = false, defaultValue = "20") Integer size) {
        return R.ok(codeMetricsService.commitPage(id, author, keyword, from, to,
                page == null ? 1 : page, size == null ? 20 : size));
    }

    /** 单次提交的改动文件清单（enrich 落库的 rdm_commit_file） */
    @GetMapping("/repos/{id}/commits/{sha}")
    public R<Map<String, Object>> commitDetail(@PathVariable Long id, @PathVariable String sha) {
        return R.ok(codeMetricsService.commitDetail(id, sha));
    }

    @GetMapping("/repos/{id}/tree")
    public R<List<Map<String, Object>>> tree(@PathVariable Long id,
                                             @RequestParam(required = false) String ref,
                                             @RequestParam(required = false) String path) {
        return R.ok(service.tree(id, ref, path));
    }

    @GetMapping("/repos/{id}/blob")
    public R<Map<String, Object>> blob(@PathVariable Long id,
                                       @RequestParam(required = false) String ref,
                                       @RequestParam String path) {
        return R.ok(service.blob(id, ref, path));
    }

    /* ---- 归档 ---- */

    @PostMapping("/repos/{id}/archive")
    public R<Map<String, Object>> archive(@PathVariable Long id,
                                          @RequestBody Map<String, Object> body,
                                          @RequestHeader("X-User-Id") Long userId) {
        String ref = body.get("ref") == null ? null : String.valueOf(body.get("ref"));
        String refType = body.get("refType") == null ? "BRANCH" : String.valueOf(body.get("refType"));
        return R.ok(service.archive(id, ref, refType, userId));
    }

    @GetMapping("/archives")
    public R<List<Map<String, Object>>> archives(@RequestParam(required = false) Long projectId,
                                                 @RequestParam(required = false) Long repoId) {
        return R.ok(service.archives(projectId, repoId));
    }
}
