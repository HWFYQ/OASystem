package com.oacloud.file.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import com.oacloud.file.entity.Catalog;
import com.oacloud.file.entity.Content;
import com.oacloud.file.entity.Dict;
import com.oacloud.file.entity.Note;
import com.oacloud.file.service.CatalogService;
import com.oacloud.file.service.NoteService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 笔记管理 Controller - 适配新精简表
 * 路径保持 /api/note 不变
 */
// @Tag：Swagger 接口分组标签
@Tag(name = "笔记管理", description = "笔记CRUD、分类管理")
// @RestController：返回 JSON；@RequestMapping 支持两个前缀（兼容旧路径）
@RestController
@RequestMapping({"/api/note", "/api/file/note"})
// @RequiredArgsConstructor：为 final 字段生成构造器注入
@RequiredArgsConstructor
// @Validated：开启方法级参数校验
@Validated
public class NoteController {

    /** 笔记业务接口 */
    private final NoteService noteService;
    /** 目录业务接口 */
    private final CatalogService catalogService;

    @Operation(summary = "分页查询笔记列表")
    @GetMapping("/page")
    public R<PageResult<Map<String, Object>>> page(@RequestParam(defaultValue = "1") Long current,
                                                   @RequestParam(defaultValue = "10") Long size,
                                                   @RequestParam(required = false) Long userId,
                                                   @RequestParam(required = false) Long catalogId,
                                                   @RequestParam(required = false) String title,
                                                   @RequestParam(required = false) String keyword) {
        // 子分类展开、关键字匹配（标题+正文）、排序、展示字段都由后端处理
        String kw = keyword != null && !keyword.isBlank() ? keyword : title;
        List<Long> catalogIds = catalogService.resolveCatalogIds(catalogId);
        IPage<Map<String, Object>> page = noteService.getNotePage(current, size, userId, catalogIds, kw);
        return R.ok(PageResult.of(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize()));
    }

    @Operation(summary = "获取笔记列表（按用户）")
    @GetMapping("/list")
    public R<List<Map<String, Object>>> getNoteList(@RequestParam(required = false) Long userId,
                                                    @RequestParam(required = false) Long catalogId,
                                                    @RequestParam(required = false) String keyword) {
        List<Long> catalogIds = catalogService.resolveCatalogIds(catalogId);
        return R.ok(noteService.getNotesByUser(userId, catalogIds, keyword));
    }

    @Operation(summary = "根据ID获取笔记详情")
    @GetMapping("/{id}")
    public R<Map<String, Object>> getById(@PathVariable Long id) {
        // 详情字段（分类名、状态名、作者、颜色、时间）由后端组装
        Map<String, Object> map = noteService.getNoteDetail(id);
        if (map == null) {
            return R.fail("笔记不存在");
        }
        return R.ok(map);
    }

    @Operation(summary = "新增笔记")
    @PostMapping({"", "/", "/create"})
    public R<Void> add(@Valid @RequestBody Note note) {
        return saveNoteInternal(note);
    }

    @Operation(summary = "更新笔记")
    @PutMapping({"", "/", "/update"})
    public R<Void> update(@Valid @RequestBody Note note) {
        return saveNoteInternal(note);
    }

    /**
     * 新增/更新共用落库逻辑：旧 Note DTO 字段转 Content 实体
     * （目录ID、颜色、附件转 extra JSON），由 Service 统一保存。
     */
    private R<Void> saveNoteInternal(Note note) {
        Content c = new Content();
        if (note.getNoteId() != null) c.setContentId(note.getNoteId());
        c.setContentType("NOTE");
        c.setTitle(note.getTitle());
        c.setContent(note.getContent());
        c.setUserId(note.getUserId() != null ? note.getUserId() : note.getCreaterId());
        if (note.getTypeId() != null) c.setTypeKey(String.valueOf(note.getTypeId()));
        if (note.getStatusId() != null) c.setStatusKey(String.valueOf(note.getStatusId()));
        Map<String, Object> extra = new HashMap<>();
        if (note.getCatalogId() != null) extra.put("catalogId", note.getCatalogId());
        if (note.getNoteColor() != null) extra.put("note_color", note.getNoteColor());
        c.setExtra(extra);
        if (note.getAttachmentId() != null) {
            c.setAttachIds(List.of(note.getAttachmentId()));
        }
        return noteService.saveNote(c) ? R.ok() : R.fail("保存笔记失败");
    }

    @Operation(summary = "删除笔记")
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        Content c = noteService.getById(id);
        if (c == null) return R.fail("笔记不存在");
        c.setIsDeleted(1);
        c.setUpdateTime(LocalDateTime.now());
        return noteService.updateById(c) ? R.ok() : R.fail("删除笔记失败");
    }

    // ====== 目录管理 ======

    @Operation(summary = "获取用户的目录结构（树形 + 笔记数量，由后端组装）")
    @GetMapping("/catalogs")
    public R<List<Map<String, Object>>> getCatalogs(@RequestParam(required = false) Long userId) {
        return R.ok(catalogService.getCatalogTree(userId));
    }

    @Operation(summary = "根据ID获取目录")
    @GetMapping("/catalog/{id}")
    public R<Map<String, Object>> getCatalogById(@PathVariable Long id) {
        Dict c = catalogService.getByCatalogId(id);
        if (c == null) return R.fail("目录不存在");
        Map<String, Object> extra = parseExtra(c.getDictColor());
        Map<String, Object> map = new HashMap<>();
        map.put("catalogId", Long.valueOf(c.getDictKey()));
        map.put("catalogName", c.getDictValue());
        map.put("parentId", extra.get("parentId") != null ? Long.valueOf(extra.get("parentId").toString()) : null);
        map.put("cataUserId", extra.get("userId") != null ? Long.valueOf(extra.get("userId").toString()) : null);
        return R.ok(map);
    }

    @Operation(summary = "新增或更新目录")
    @PostMapping("/catalog")
    public R<Void> addCatalog(@RequestBody Catalog catalog) {
        Map<String, Object> m = new HashMap<>();
        m.put("catalogId", catalog.getCatalogId());
        m.put("catalogName", catalog.getCatalogName());
        m.put("parentId", catalog.getParentId());
        m.put("cataUserId", catalog.getCataUserId());
        return catalogService.saveCatalog(m) ? R.ok() : R.fail("保存目录失败");
    }

    @Operation(summary = "更新目录")
    @PutMapping("/catalog")
    public R<Void> updateCatalog(@RequestBody Catalog catalog) {
        Map<String, Object> m = new HashMap<>();
        m.put("catalogId", catalog.getCatalogId());
        m.put("catalogName", catalog.getCatalogName());
        m.put("parentId", catalog.getParentId());
        m.put("cataUserId", catalog.getCataUserId());
        return catalogService.saveCatalog(m) ? R.ok() : R.fail("更新目录失败");
    }

    @Operation(summary = "删除目录")
    @DeleteMapping("/catalog/{id}")
    public R<Void> deleteCatalog(@PathVariable Long id) {
        return catalogService.removeCatalogById(id) ? R.ok() : R.fail("删除目录失败");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseExtra(String dictColor) {
        if (dictColor == null || dictColor.isEmpty()) return new HashMap<>();
        try {
            return com.alibaba.fastjson2.JSON.parseObject(dictColor, Map.class);
        } catch (Exception e) {
            return new HashMap<>();
        }
    }
}
