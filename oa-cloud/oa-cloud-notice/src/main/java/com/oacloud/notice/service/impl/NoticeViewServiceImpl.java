package com.oacloud.notice.service.impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.notice.entity.Dict;
import com.oacloud.notice.entity.FileList;
import com.oacloud.notice.entity.NoticeContent;
import com.oacloud.notice.entity.NoticeRel;
import com.oacloud.notice.entity.User;
import com.oacloud.notice.mapper.DictMapper;
import com.oacloud.notice.mapper.FileListMapper;
import com.oacloud.notice.mapper.NoticeContentMapper;
import com.oacloud.notice.mapper.NoticeRelMapper;
import com.oacloud.notice.mapper.UserMapper;
import com.oacloud.notice.service.NoticeViewService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 公告展示数据组装：所有业务判断（可见范围、已读、类型/状态名称与颜色、
 * 发布人、附件、内容预览）都在后端完成，前端直接渲染。
 */
@Service
@RequiredArgsConstructor
public class NoticeViewServiceImpl implements NoticeViewService {

    /** 时间统一输出格式 */
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    /** 已发布状态的字典编码（notice_status=41），无发布权限者仅可见此状态 */
    private static final String PUBLISHED_KEY = "41";

    /** 通知主体 Mapper */
    private final NoticeContentMapper contentMapper;
    /** 通知-用户关联 Mapper（已读标记/收件范围） */
    private final NoticeRelMapper relMapper;
    /** 用户表 Mapper（发布人/收件人姓名） */
    private final UserMapper userMapper;
    /** 字典表 Mapper（类型/状态名称与颜色） */
    private final DictMapper dictMapper;
    /** 文件表 Mapper（附件信息） */
    private final FileListMapper fileListMapper;

    /**
     * 公告列表分页查询 + 展示组装：可见范围过滤（无发布权限只见已发布）、
     * 已读标记、类型/状态名称与颜色、发布人、附件、内容预览一次组装完成。
     */
    @Override
    public IPage<Map<String, Object>> listNotices(Long current, Long size, Long userId, String title,
                                                  Long typeId, Long statusId, String startDate, String endDate,
                                                  boolean canPublish, boolean plainTimeSort) {
        LambdaQueryWrapper<NoticeContent> qw = new LambdaQueryWrapper<>();
        // 固定查公告类型，并排除已逻辑删除的记录
        qw.eq(NoticeContent::getContentType, NoticeContent.NOTICE);
        qw.and(w -> w.eq(NoticeContent::getIsDeleted, 0).or().isNull(NoticeContent::getIsDeleted));
        if (title != null && !title.isBlank()) qw.like(NoticeContent::getTitle, title.trim());
        if (typeId != null) qw.eq(NoticeContent::getTypeKey, typeId.intValue());
        if (statusId != null) qw.eq(NoticeContent::getStatusKey, statusId.intValue());
        // 无发布权限的用户只能看到已发布公告
        if (!canPublish) {
            qw.and(w -> w.eq(NoticeContent::getStatusKey, Integer.valueOf(PUBLISHED_KEY))
                    .or().isNull(NoticeContent::getStatusKey));
        }
        LocalDateTime from = parseDateStart(startDate);
        LocalDateTime to = parseDateEnd(endDate);
        if (from != null) qw.ge(NoticeContent::getCreateTime, from);
        if (to != null) qw.le(NoticeContent::getCreateTime, to);
        // 公告管理页保留「置顶优先」；小铃铛等最新动态场景只按发布时间倒序，避免旧置顶公告压住新催办
        if (!plainTimeSort) qw.orderByDesc(NoticeContent::getTop);
        qw.orderByDesc(NoticeContent::getCreateTime);

        Page<NoticeContent> p = contentMapper.selectPage(new Page<>(current, size), qw);
        List<NoticeContent> rows = p.getRecords();

        Map<Long, Integer> readMap = readFlags(rows, userId);
        Map<Long, List<Long>> targetMap = targetsOf(rows);
        Map<Long, String> userNames = userNames();

        List<Map<String, Object>> records = new ArrayList<>();
        for (NoticeContent n : rows) {
            Map<String, Object> m = toView(n, userId, readMap.get(n.getContentId()));
            m.put("contentPreview", preview(n.getContent()));
            m.put("scope", scopeOf(n, targetMap.getOrDefault(n.getContentId(), List.of()), userNames));
            records.add(m);
        }

        Page<Map<String, Object>> result = new Page<>(p.getCurrent(), p.getSize(), p.getTotal());
        result.setRecords(records);
        return result;
    }

    /** 公告详情：正文 + 已读态 + 收件范围 + 附件列表一次组装 */
    @Override
    public Map<String, Object> getDetail(Long id, Long userId) {
        NoticeContent n = contentMapper.selectById(id);
        if (n == null) return null;
        Integer readFlag = readFlags(List.of(n), userId).get(id);
        Map<String, Object> m = toView(n, userId, readFlag);
        m.put("scope", scopeOf(n, targetsOf(List.of(n)).getOrDefault(id, List.of()), userNames()));
        m.put("attachments", buildAttachments(n.getAttachIds()));
        return m;
    }

    /**
     * 字典项查询（notice_type / notice_status）：名称、颜色、hex 颜色一次输出；
     * 字典表不可用时返回内置兜底，保证页面可渲染。
     */
    @Override
    public List<Map<String, Object>> getDict(String model) {
        if (model == null || model.isBlank()) return List.of();
        List<Map<String, Object>> list = new ArrayList<>();
        try {
            LambdaQueryWrapper<Dict> qw = new LambdaQueryWrapper<>();
            qw.eq(Dict::getDictModel, model.trim()).orderByAsc(Dict::getSortValue).orderByAsc(Dict::getDictId);
            for (Dict d : dictMapper.selectList(qw)) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", d.getDictKey());
                item.put("key", d.getDictKey());
                item.put("name", d.getDictValue());
                item.put("value", d.getDictValue());
                item.put("color", tagTypeOf(d.getDictColor()));
                item.put("hexColor", d.getDictColor());
                list.add(item);
            }
        } catch (Exception ignored) {
            // 字典表不可用时使用内置兜底，保证页面可渲染
        }
        if (list.isEmpty()) list = defaultDict(model);
        return list;
    }

    /* =================== 组装 =================== */

    /** 主体展示 Map：新旧字段名双输出 + 紧急标记 + 类型/状态字典名称与颜色 */
    private Map<String, Object> toView(NoticeContent n, Long userId, Integer readFlag) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("noticeId", n.getContentId());
        m.put("noticeTitle", n.getTitle());
        m.put("noticeContent", n.getContent());
        m.put("noticeTime", n.getCreateTime() == null ? "" : n.getCreateTime().format(TIME_FMT));
        m.put("publisher", publisherOf(n));
        m.put("userId", n.getUserId());
        m.put("top", n.getTop() != null && n.getTop() == 1);
        m.put("urgent", Boolean.TRUE.equals(extractUrgent(n.getExtra())));
        m.put("isRead", Objects.equals(readFlag, 1));
        // 系统通知扩展字段：催办等消息靠 noticeType 渲染专属标签
        JSONObject extra = parseExtra(n.getExtra());
        if (extra != null) {
            String noticeType = extra.getString("noticeType");
            m.put("noticeType", noticeType);
            m.put("processId", extra.get("processId"));
            // 只有催办通知直接跳「我的待办」，让收件人点开就能处理；
            // 其余通知（普通公告等）不输出跳转路由，由前端落到通知公告页。
            if ("URGE".equals(noticeType)) m.put("jumpRoute", "/process/myTodo");
        }

        Map<String, Object> type = dictItem("notice_type", n.getTypeKey());
        m.put("typeId", type.get("id"));
        m.put("typeName", type.get("name"));
        m.put("typeColor", type.get("color"));

        Map<String, Object> status = dictItem("notice_status", n.getStatusKey());
        m.put("statusId", status.get("id"));
        m.put("statusName", status.get("name"));
        m.put("statusColor", status.get("color"));
        return m;
    }

    /** 发布人姓名：优先 extra 发布时快照，其次用户表真实姓名，兜底"系统" */
    private String publisherOf(NoticeContent n) {
        JSONObject extra = parseExtra(n.getExtra());
        String name = extra == null ? null : extra.getString("publisherName");
        if (name != null && !name.isBlank()) return name;
        if (n.getUserId() == null) return "系统";
        try {
            User u = userMapper.selectById(n.getUserId());
            if (u != null) {
                if (u.getUserRealname() != null && !u.getUserRealname().isBlank()) return u.getUserRealname();
                if (u.getUserName() != null && !u.getUserName().isBlank()) return u.getUserName();
            }
        } catch (Exception ignored) {
            // 用户表不可用时走兜底
        }
        return "系统";
    }

    /** 可见范围标签：优先 extra.scope 自定义描述，否则取收件人姓名，无收件人视为全员(all) */
    private List<String> scopeOf(NoticeContent n, List<Long> targetIds, Map<Long, String> userNames) {
        JSONObject extra = parseExtra(n.getExtra());
        Object raw = extra == null ? null : extra.get("scope");
        if (raw instanceof Collection<?> values && !values.isEmpty()) {
            List<String> scope = new ArrayList<>();
            for (Object v : values) {
                if (v != null) scope.add(String.valueOf(v));
            }
            if (!scope.isEmpty()) return scope;
        }
        if (targetIds == null || targetIds.isEmpty()) return List.of("all");
        List<String> names = new ArrayList<>();
        for (Long id : targetIds) {
            String name = userNames.get(id);
            if (name != null) names.add(name);
        }
        return names.isEmpty() ? List.of("all") : names;
    }

    /** 按字典 key 取单条字典项，查不到返回"未分类"兜底 */
    private Map<String, Object> dictItem(String model, Integer key) {
        String dictKey = key == null ? "" : String.valueOf(key);
        for (Map<String, Object> item : getDict(model)) {
            if (dictKey.equals(String.valueOf(item.get("id")))) {
                return item;
            }
        }
        Map<String, Object> fallback = new LinkedHashMap<>();
        fallback.put("id", key);
        fallback.put("name", key == null ? "未分类" : String.valueOf(key));
        fallback.put("color", "info");
        return fallback;
    }

    /** 批量取当前用户已读标记（noticeId -> readFlag），一次查询避免 N+1 */
    private Map<Long, Integer> readFlags(List<NoticeContent> notices, Long userId) {
        Map<Long, Integer> map = new HashMap<>();
        if (userId == null || notices == null || notices.isEmpty()) return map;
        List<Long> ids = new ArrayList<>();
        for (NoticeContent n : notices) if (n.getContentId() != null) ids.add(n.getContentId());
        if (ids.isEmpty()) return map;
        LambdaQueryWrapper<NoticeRel> qw = new LambdaQueryWrapper<>();
        qw.eq(NoticeRel::getRelType, NoticeRel.TYPE_NOTICE_USER)
                .eq(NoticeRel::getTargetId, userId)
                .in(NoticeRel::getSourceId, ids);
        for (NoticeRel r : relMapper.selectList(qw)) {
            map.put(r.getSourceId(), r.getReadFlag());
        }
        return map;
    }

    /** 批量取公告收件人（noticeId -> 目标用户ID列表） */
    private Map<Long, List<Long>> targetsOf(List<NoticeContent> notices) {
        Map<Long, List<Long>> map = new HashMap<>();
        if (notices == null || notices.isEmpty()) return map;
        List<Long> ids = new ArrayList<>();
        for (NoticeContent n : notices) if (n.getContentId() != null) ids.add(n.getContentId());
        if (ids.isEmpty()) return map;
        LambdaQueryWrapper<NoticeRel> qw = new LambdaQueryWrapper<>();
        qw.eq(NoticeRel::getRelType, NoticeRel.TYPE_NOTICE_USER).in(NoticeRel::getSourceId, ids);
        for (NoticeRel r : relMapper.selectList(qw)) {
            map.computeIfAbsent(r.getSourceId(), k -> new ArrayList<>()).add(r.getTargetId());
        }
        return map;
    }

    /** 收件人姓名缓存：一次取回，避免逐条查库 */
    private Map<Long, String> userNames() {
        Map<Long, String> map = new HashMap<>();
        try {
            for (User u : userMapper.selectList(null)) {
                if (u == null || u.getUserId() == null) continue;
                String name = u.getUserRealname() != null && !u.getUserRealname().isBlank()
                        ? u.getUserRealname() : u.getUserName();
                map.put(u.getUserId(), name == null ? String.valueOf(u.getUserId()) : name);
            }
        } catch (Exception ignored) {
            // 用户表不可用时退化为不展示范围名称
        }
        return map;
    }

    /**
     * 附件列表组装：解析 attachIds JSON → 批量查文件表 → 输出名称/大小/下载与预览地址；
     * 文件表查不到时降级为占位附件（可下载不可预览）。
     */
    private List<Map<String, Object>> buildAttachments(String attachIdsJson) {
        if (attachIdsJson == null || attachIdsJson.isBlank()) return List.of();
        List<?> rawIds;
        try {
            Object parsed = JSON.parse(attachIdsJson);
            rawIds = parsed instanceof List<?> l ? l : List.of(parsed);
        } catch (Exception e) {
            return List.of();
        }
        List<Long> ids = new ArrayList<>();
        for (Object o : rawIds) {
            Long id = toLong(o);
            if (id != null) ids.add(id);
        }
        if (ids.isEmpty()) return List.of();

        Map<Long, FileList> fileMap = new HashMap<>();
        try {
            for (FileList f : fileListMapper.selectBatchIds(ids)) {
                if (f != null && f.getFileId() != null) fileMap.put(f.getFileId(), f);
            }
        } catch (Exception ignored) {
            // 文件表不可用时降级为占位附件
        }

        List<Map<String, Object>> attachments = new ArrayList<>();
        for (Long id : ids) {
            FileList f = fileMap.get(id);
            Map<String, Object> att = new HashMap<>();
            att.put("id", id);
            att.put("downloadUrl", "/api/file/download/" + id);
            att.put("previewUrl", "/api/file/preview/" + id);
            if (f == null) {
                att.put("name", "附件 " + id);
                att.put("size", "—");
                att.put("previewable", false);
            } else {
                String suffix = f.getFileShuffix() == null ? "" : f.getFileShuffix();
                att.put("name", buildName(f.getFileName(), suffix, id));
                att.put("size", f.getFileSize());
                att.put("suffix", suffix);
                att.put("previewable", isPreviewable(suffix));
            }
            attachments.add(att);
        }
        return attachments;
    }

    private String buildName(String fileName, String suffix, Long id) {
        String name = (fileName == null || fileName.isBlank()) ? ("附件 " + id) : fileName.trim();
        if (!suffix.isBlank() && !name.toLowerCase(Locale.ROOT).endsWith(suffix.toLowerCase(Locale.ROOT))) {
            name = name + suffix;
        }
        return name;
    }

    private boolean isPreviewable(String suffix) {
        String s = suffix == null ? "" : suffix.toLowerCase(Locale.ROOT);
        return ".pdf".equals(s) || ".jpg".equals(s) || ".jpeg".equals(s) || ".png".equals(s)
                || ".gif".equals(s) || ".webp".equals(s) || ".bmp".equals(s);
    }

    /** 内容预览：剔除 HTML 标签与多余空白后截取前 60 字 */
    private String preview(String content) {
        if (content == null || content.isBlank()) return "";
        String text = content.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
        return text.length() > 60 ? text.substring(0, 60) + "..." : text;
    }

    private Long toLong(Object o) {
        if (o == null) return null;
        if (o instanceof Number n) return n.longValue();
        try {
            String s = String.valueOf(o).trim();
            return s.isEmpty() ? null : Long.valueOf(s);
        } catch (Exception e) {
            return null;
        }
    }

    private JSONObject parseExtra(String extraJson) {
        if (extraJson == null || extraJson.isBlank()) return null;
        try {
            Object o = JSON.parse(extraJson);
            return o instanceof JSONObject jo ? jo : null;
        } catch (Exception e) {
            return null;
        }
    }

    private Boolean extractUrgent(String extraJson) {
        JSONObject extra = parseExtra(extraJson);
        if (extra == null) return Boolean.FALSE;
        Object v = extra.get("noticeUrgent");
        return v == null ? Boolean.FALSE : Boolean.valueOf(v.toString());
    }

    /** 字典颜色(hex) → 前端 el-tag 的 type */
    private String tagTypeOf(String hexColor) {
        if (hexColor == null || hexColor.isBlank()) return "info";
        String c = hexColor.trim().toUpperCase(Locale.ROOT);
        return switch (c) {
            case "#409EFF", "#368BFF" -> "primary";
            case "#67C23A", "#18B99A" -> "success";
            case "#E6A23C", "#F0A72D" -> "warning";
            case "#F56C6C", "#EF6B73" -> "danger";
            default -> "info";
        };
    }

    private List<Map<String, Object>> defaultDict(String model) {
        List<Map<String, Object>> list = new ArrayList<>();
        if ("notice_type".equals(model)) {
            list.add(dict("401", "公司公告", "primary"));
            list.add(dict("402", "部门通知", "warning"));
            list.add(dict("403", "制度规章", "success"));
            list.add(dict("404", "紧急通知", "danger"));
        } else if ("notice_status".equals(model)) {
            list.add(dict("40", "草稿", "info"));
            list.add(dict("41", "已发布", "success"));
            list.add(dict("42", "已下架", "danger"));
        }
        return list;
    }

    private Map<String, Object> dict(String key, String value, String color) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", key);
        item.put("key", key);
        item.put("name", value);
        item.put("value", value);
        item.put("color", color);
        return item;
    }

    private LocalDateTime parseDateStart(String date) {
        if (date == null || date.isBlank()) return null;
        try {
            return LocalDate.parse(date.trim()).atStartOfDay();
        } catch (Exception e) {
            return null;
        }
    }

    private LocalDateTime parseDateEnd(String date) {
        if (date == null || date.isBlank()) return null;
        try {
            return LocalDate.parse(date.trim()).atTime(23, 59, 59);
        } catch (Exception e) {
            return null;
        }
    }
}
