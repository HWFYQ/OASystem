package com.oacloud.file.service.impl;

import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.oacloud.file.entity.Content;
import com.oacloud.file.entity.Dict;
import com.oacloud.file.entity.User;
import com.oacloud.file.mapper.ContentMapper;
import com.oacloud.file.mapper.DictMapper;
import com.oacloud.file.mapper.UserMapper;
import com.oacloud.file.service.NoteService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 笔记业务实现：笔记存 aoa_content（content_type='NOTE'），
 * 目录/颜色存 extra JSON，分类名称与作者姓名后端组装。
 */
// @Service：注册为业务 Bean；继承 ServiceImpl 获得 MyBatis-Plus 通用 CRUD
@Service
public class NoteServiceImpl extends ServiceImpl<ContentMapper, Content> implements NoteService {

    /** 内容类型常量：笔记 */
    private static final String CONTENT_TYPE_NOTE = "NOTE";
    /** 时间统一输出格式 */
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 字典 Mapper（笔记分类/类型名称） */
    @Resource
    private DictMapper dictMapper;
    /** 用户 Mapper（作者姓名） */
    @Resource
    private UserMapper userMapper;

    /**
     * 笔记分页查询：复用 buildQuery 组装过滤条件，记录经 toNoteMap 转展示 Map。
     */
    @Override
    public IPage<Map<String, Object>> getNotePage(Long current, Long size, Long userId, List<Long> catalogIds, String keyword) {
        QueryWrapper<Content> qw = buildQuery(userId, catalogIds, keyword);
        IPage<Content> p = this.page(new Page<>(current, size), qw);

        List<Map<String, Object>> records = new ArrayList<>();
        for (Content c : p.getRecords()) {
            records.add(toNoteMap(c));
        }
        Page<Map<String, Object>> result = new Page<>(p.getCurrent(), p.getSize(), p.getTotal());
        result.setRecords(records);
        return result;
    }

    /** 笔记列表（不分页，Feign/下拉场景用） */
    @Override
    public List<Map<String, Object>> getNotesByUser(Long userId, List<Long> catalogIds, String keyword) {
        QueryWrapper<Content> qw = buildQuery(userId, catalogIds, keyword);
        List<Map<String, Object>> res = new ArrayList<>();
        for (Content c : this.list(qw)) res.add(toNoteMap(c));
        return res;
    }

    /** 笔记详情 */
    @Override
    public Map<String, Object> getNoteDetail(Long id) {
        Content c = this.getById(id);
        return c == null ? null : toNoteMap(c);
    }

    /**
     * 组装笔记查询条件：类型固定 NOTE、未删除、用户/关键字/目录过滤
     * （目录过滤用 MySQL JSON 函数直接查 extra.catalogId，无需应用层展开）。
     */
    private QueryWrapper<Content> buildQuery(Long userId, List<Long> catalogIds, String keyword) {
        QueryWrapper<Content> qw = new QueryWrapper<>();
        qw.eq("content_type", CONTENT_TYPE_NOTE);
        qw.and(w -> w.eq("is_deleted", 0).or().isNull("is_deleted"));
        if (userId != null) qw.eq("user_id", userId);
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            qw.and(w -> w.like("title", kw).or().like("content", kw));
        }
        if (catalogIds != null && !catalogIds.isEmpty()) {
            // 分类过滤含子分类，ids 由 CatalogService 解析（都是数字，安全）
            String inSql = catalogIds.stream()
                    .filter(Objects::nonNull)
                    .map(String::valueOf)
                    .collect(Collectors.joining(","));
            if (!inSql.isEmpty()) {
                qw.apply("JSON_UNQUOTE(JSON_EXTRACT(extra, '$.catalogId')) IN (" + inSql + ")");
            }
        }
        qw.orderByDesc("update_time");
        return qw;
    }

    /** Map 入参保存笔记：逐字段转 Content 实体（目录/颜色进 extra，附件进 attachIds） */
    @Override
    public boolean saveNote(Map<String, Object> noteMap) {
        // 从 Map 构造 Content
        Content c = new Content();
        if (noteMap.get("contentId") != null) {
            c.setContentId(Long.valueOf(noteMap.get("contentId").toString()));
        }
        if (noteMap.get("noteId") != null) {
            c.setContentId(Long.valueOf(noteMap.get("noteId").toString()));
        }
        c.setContentType(CONTENT_TYPE_NOTE);
        c.setTitle((String) noteMap.get("title"));
        c.setContent((String) noteMap.get("content"));

        if (noteMap.get("userId") != null) {
            c.setUserId(Long.valueOf(noteMap.get("userId").toString()));
        } else if (noteMap.get("createrId") != null) {
            c.setUserId(Long.valueOf(noteMap.get("createrId").toString()));
        }
        if (noteMap.get("typeId") != null) {
            c.setTypeKey(String.valueOf(noteMap.get("typeId")));
        }
        if (noteMap.get("statusId") != null) {
            c.setStatusKey(String.valueOf(noteMap.get("statusId")));
        }

        // extra: catalogId, note_color
        Map<String, Object> extra = c.getExtra() == null ? new HashMap<>() : new HashMap<>(c.getExtra());
        if (noteMap.get("catalogId") != null) {
            extra.put("catalogId", noteMap.get("catalogId"));
        }
        if (noteMap.get("noteColor") != null) {
            extra.put("note_color", noteMap.get("noteColor"));
        }
        c.setExtra(extra);

        // attachIds
        if (noteMap.get("attachmentId") != null) {
            try {
                List<Long> att = JSON.parseArray(String.valueOf(noteMap.get("attachmentId")), Long.class);
                c.setAttachIds(att);
            } catch (Exception ignore) {}
        }

        return saveNote(c);
    }

    /** Content 入参保存笔记：新增/更新统一走 saveOrUpdate（无 ID 插入，有 ID 更新） */
    @Override
    public boolean saveNote(Content note) {
        if (note.getContentType() == null) note.setContentType(CONTENT_TYPE_NOTE);
        // 分类名称由后端从字典补齐，避免前端只存ID导致列表无名称
        Map<String, Object> extra = note.getExtra() == null ? new HashMap<>() : new HashMap<>(note.getExtra());
        if (extra.get("catalogId") != null && extra.get("catalogName") == null) {
            String name = dictName("note_catalog", String.valueOf(extra.get("catalogId")));
            if (name != null) extra.put("catalogName", name);
        }
        note.setExtra(extra);
        LocalDateTime now = LocalDateTime.now();
        if (note.getContentId() == null) {
            note.setCreateTime(now);
            note.setIsDeleted(0);
        }
        note.setUpdateTime(now);
        if (note.getTop() == null) note.setTop(0);
        return this.saveOrUpdate(note);
    }

    /** 从 extra JSON 中安全取出目录ID（非数字返回 null） */
    private Long getExtraCatalogId(Map<String, Object> extra) {
        if (extra == null || extra.get("catalogId") == null) return null;
        try {
            return Long.valueOf(extra.get("catalogId").toString());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 笔记展示字段：分类名、状态名、作者、颜色、时间格式化全部由后端组装
     */
    private Map<String, Object> toNoteMap(Content c) {
        Map<String, Object> m = new LinkedHashMap<>();
        Long id = c.getContentId();
        Long catalogId = getExtraCatalogId(c.getExtra());

        m.put("id", id);
        m.put("noteId", id);
        m.put("contentId", id);
        m.put("noteTitle", c.getTitle() == null ? "" : c.getTitle());
        m.put("noteContent", c.getContent() == null ? "" : c.getContent());
        m.put("title", c.getTitle());
        m.put("content", c.getContent());
        m.put("catalogId", catalogId);
        m.put("catalogName", catalogNameOf(c.getExtra(), catalogId));
        m.put("createTime", formatTime(c.getCreateTime()));
        m.put("updateTime", formatTime(c.getUpdateTime() != null ? c.getUpdateTime() : c.getCreateTime()));
        m.put("modifyTime", formatTime(c.getUpdateTime()));

        Integer statusId = toIntOrNull(c.getStatusKey());
        m.put("statusId", statusId);
        m.put("statusName", dictName("note_status", c.getStatusKey()));
        m.put("typeId", toLongOrNull(c.getTypeKey()));

        m.put("userId", c.getUserId());
        m.put("createrId", c.getUserId());
        String author = authorOf(c.getUserId());
        m.put("author", author);
        m.put("authorName", author);

        m.put("attachmentId", c.getAttachIds());
        String color = c.getExtra() == null || c.getExtra().get("note_color") == null
                ? null : String.valueOf(c.getExtra().get("note_color"));
        if (color == null || color.isBlank()) color = paletteColor(id);
        m.put("noteColor", color);
        m.put("color", color);
        return m;
    }

    private String catalogNameOf(Map<String, Object> extra, Long catalogId) {
        if (extra != null) {
            Object name = extra.get("catalogName");
            if (name != null && !String.valueOf(name).isBlank()) return String.valueOf(name);
        }
        if (catalogId != null) {
            String dictName = dictName("note_catalog", String.valueOf(catalogId));
            if (dictName != null) return dictName;
        }
        return "未分类";
    }

    /** 字典名称：从 aoa_dict 读取，读不到返回 null */
    private String dictName(String model, String key) {
        if (model == null || key == null || key.isBlank() || dictMapper == null) return null;
        try {
            QueryWrapper<Dict> qw = new QueryWrapper<>();
            qw.eq("dict_model", model).eq("dict_key", key.trim()).last("LIMIT 1");
            Dict d = dictMapper.selectOne(qw);
            return d == null ? null : d.getDictValue();
        } catch (Exception ignored) {
            return null;
        }
    }

    private String authorOf(Long userId) {
        if (userId == null) return "系统";
        try {
            User u = userMapper.selectById(userId);
            if (u != null) {
                if (u.getUserRealname() != null && !u.getUserRealname().isBlank()) return u.getUserRealname();
                if (u.getUserName() != null && !u.getUserName().isBlank()) return u.getUserName();
            }
        } catch (Exception ignored) {
            // 用户表不可用时兜底
        }
        return "系统";
    }

    /** 未指定颜色时按笔记ID稳定取色，避免前端自行分配 */
    private String paletteColor(Long id) {
        String[] palette = {"#409EFF", "#67C23A", "#E6A23C", "#F56C6C", "#909399", "#A855F7", "#06B6D4", "#F97316"};
        int idx = id == null ? 0 : (int) (Math.abs(id) % palette.length);
        return palette[idx];
    }

    private String formatTime(LocalDateTime time) {
        return time == null ? "" : time.format(TIME_FMT);
    }

    private Integer toIntOrNull(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return Integer.valueOf(value.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private Long toLongOrNull(String value) {
        Integer i = toIntOrNull(value);
        return i == null ? null : i.longValue();
    }
}
