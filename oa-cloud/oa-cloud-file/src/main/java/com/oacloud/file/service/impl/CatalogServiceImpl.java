package com.oacloud.file.service.impl;

import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.oacloud.file.entity.Content;
import com.oacloud.file.entity.Dict;
import com.oacloud.file.mapper.ContentMapper;
import com.oacloud.file.mapper.DictMapper;
import com.oacloud.file.service.CatalogService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.io.Serializable;
import java.util.*;

/**
 * 笔记目录业务实现：目录复用字典表 aoa_dict（dict_model='note_catalog'），
 * parentId/所有者 存 dict_color 字段（复用为 extra JSON）。
 */
// @Service：注册为业务 Bean；继承 ServiceImpl 获得 MyBatis-Plus 通用 CRUD
@Service
public class CatalogServiceImpl extends ServiceImpl<DictMapper, Dict> implements CatalogService {

    /** 目录字典分组名常量 */
    private static final String MODEL_NOTE_CATALOG = "note_catalog";

    /** 内容 Mapper（目录下笔记数量统计） */
    @Resource
    private ContentMapper contentMapper;

    /** 某用户的目录列表（按 extra.userId 过滤） */
    @Override
    public List<Map<String, Object>> getCatalogsByUser(Long userId) {
        QueryWrapper<Dict> qw = new QueryWrapper<>();
        qw.eq("dict_model", MODEL_NOTE_CATALOG);
        List<Dict> list = this.list(qw);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Dict d : list) {
            Map<String, Object> extra = parseExtra(d.getDictColor());
            if (userId != null && extra.get("userId") != null) {
                Long uid = Long.valueOf(extra.get("userId").toString());
                if (!uid.equals(userId)) continue;
            }
            Map<String, Object> m = new HashMap<>();
            m.put("catalogId", Long.valueOf(d.getDictKey()));
            m.put("catalogName", d.getDictValue());
            m.put("parentId", extra.get("parentId") != null ? Long.valueOf(extra.get("parentId").toString()) : null);
            m.put("cataUserId", extra.get("userId") != null ? Long.valueOf(extra.get("userId").toString()) : null);
            result.add(m);
        }
        return result;
    }

    /**
     * 目录树：平铺列表 → 内存组树（parentId 连边）→ 自底向上累加各节点笔记数。
     */
    @Override
    public List<Map<String, Object>> getCatalogTree(Long userId) {
        List<Map<String, Object>> flat = getCatalogsByUser(userId);
        Map<Long, Long> ownCounts = noteCounts(userId);

        Map<Long, Map<String, Object>> nodeMap = new LinkedHashMap<>();
        for (Map<String, Object> m : flat) {
            Long id = toLong(m.get("catalogId"));
            if (id == null) continue;
            m.put("id", id);
            m.put("noteCount", ownCounts.getOrDefault(id, 0L));
            m.put("children", new ArrayList<Map<String, Object>>());
            nodeMap.put(id, m);
        }

        List<Map<String, Object>[]> edges = new ArrayList<>();
        for (Map<String, Object> m : nodeMap.values()) {
            Long parentId = toLong(m.get("parentId"));
            if (parentId == null || parentId == 0L || !nodeMap.containsKey(parentId)) continue;
            edges.add(new Map[]{nodeMap.get(parentId), m});
        }
        for (Map<String, Object>[] edge : edges) {
            getChildren(edge[0]).add(edge[1]);
        }

        List<Map<String, Object>> roots = new ArrayList<>();
        for (Map<String, Object> m : nodeMap.values()) {
            Long parentId = toLong(m.get("parentId"));
            if (parentId == null || parentId == 0L || !nodeMap.containsKey(parentId)) roots.add(m);
        }
        for (Map<String, Object> root : roots) sumCount(root);
        return roots;
    }

    /**
     * 解析"目录ID + 全部子孙目录ID"（DFS 深度优先遍历，供笔记按分类过滤用）。
     */
    @Override
    public List<Long> resolveCatalogIds(Long catalogId) {
        if (catalogId == null) return List.of();
        Map<Long, List<Long>> childrenMap = new HashMap<>();
        for (Dict d : this.list(new QueryWrapper<Dict>().eq("dict_model", MODEL_NOTE_CATALOG))) {
            Long id = toLong(d.getDictKey());
            if (id == null) continue;
            Map<String, Object> extra = parseExtra(d.getDictColor());
            Long parentId = extra.get("parentId") != null ? toLong(extra.get("parentId").toString()) : null;
            if (parentId != null) childrenMap.computeIfAbsent(parentId, k -> new ArrayList<>()).add(id);
        }
        List<Long> ids = new ArrayList<>();
        Deque<Long> stack = new ArrayDeque<>();
        stack.push(catalogId);
        while (!stack.isEmpty()) {
            Long cur = stack.pop();
            if (ids.contains(cur)) continue;
            ids.add(cur);
            List<Long> kids = childrenMap.get(cur);
            if (kids != null) for (Long k : kids) stack.push(k);
        }
        return ids;
    }

    /** 统计每个分类下的笔记数（含子分类由 sumCount 累加） */
    private Map<Long, Long> noteCounts(Long userId) {
        Map<Long, Long> counts = new HashMap<>();
        try {
            QueryWrapper<Content> qw = new QueryWrapper<>();
            qw.eq("content_type", "NOTE")
                    .and(w -> w.eq("is_deleted", 0).or().isNull("is_deleted"))
                    .select("content_id", "extra");
            if (userId != null) qw.eq("user_id", userId);
            for (Content c : contentMapper.selectList(qw)) {
                Long catalogId = catalogIdOfExtra(c.getExtra());
                if (catalogId != null) counts.merge(catalogId, 1L, Long::sum);
            }
        } catch (Exception ignored) {
            // 统计失败不影响分类展示
        }
        return counts;
    }

    private Long catalogIdOfExtra(Map<String, Object> extra) {
        if (extra == null || extra.get("catalogId") == null) return null;
        return toLong(extra.get("catalogId").toString());
    }

    private long sumCount(Map<String, Object> node) {
        long total = node.get("noteCount") == null ? 0L : ((Number) node.get("noteCount")).longValue();
        for (Map<String, Object> child : getChildren(node)) {
            total += sumCount(child);
        }
        node.put("noteCount", total);
        return total;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> getChildren(Map<String, Object> node) {
        Object children = node.get("children");
        if (!(children instanceof List)) {
            children = new ArrayList<Map<String, Object>>();
            node.put("children", children);
        }
        return (List<Map<String, Object>>) children;
    }

    private Long toLong(Object value) {
        if (value == null) return null;
        try {
            String s = String.valueOf(value).trim();
            return s.isEmpty() ? null : Long.valueOf(s);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 保存目录：parentId/所有者打包进 dict_color（extra JSON）；
     * 有 ID 走更新（不存在则补插），无 ID 用时间戳生成新目录ID后插入。
     */
    @Override
    public boolean saveCatalog(Map<String, Object> catalogMap) {
        Long catalogId = catalogMap.get("catalogId") != null ? Long.valueOf(catalogMap.get("catalogId").toString()) : null;
        String catalogName = (String) catalogMap.get("catalogName");
        Object parentId = catalogMap.get("parentId");
        Object cataUserId = catalogMap.get("cataUserId") != null ? catalogMap.get("cataUserId") : catalogMap.get("userId");

        Map<String, Object> extra = new HashMap<>();
        if (parentId != null) extra.put("parentId", parentId);
        if (cataUserId != null) extra.put("userId", cataUserId);
        String extraJson = JSON.toJSONString(extra);

        if (catalogId != null) {
            // update
            UpdateWrapper<Dict> uw = new UpdateWrapper<>();
            uw.eq("dict_model", MODEL_NOTE_CATALOG).eq("dict_key", String.valueOf(catalogId));
            Dict d = new Dict();
            d.setDictModel(MODEL_NOTE_CATALOG);
            d.setDictKey(String.valueOf(catalogId));
            d.setDictValue(catalogName);
            d.setDictColor(extraJson);
            Dict exists = this.getOne(new QueryWrapper<Dict>()
                    .eq("dict_model", MODEL_NOTE_CATALOG)
                    .eq("dict_key", String.valueOf(catalogId)));
            if (exists != null) {
                return this.update(d, uw);
            } else {
                return this.save(d);
            }
        } else {
            // insert: 生成新ID用时间戳模拟
            Long newId = System.currentTimeMillis();
            Dict d = new Dict();
            d.setDictModel(MODEL_NOTE_CATALOG);
            d.setDictKey(String.valueOf(newId));
            d.setDictValue(catalogName);
            d.setDictColor(extraJson);
            return this.save(d);
        }
    }

    /** 按目录ID取字典记录 */
    @Override
    public Dict getByCatalogId(Long catalogId) {
        return this.getOne(new QueryWrapper<Dict>()
                .eq("dict_model", MODEL_NOTE_CATALOG)
                .eq("dict_key", String.valueOf(catalogId)));
    }

    /** 删除目录字典记录（其下笔记 catalogId 失效后归入未分类展示） */
    @Override
    public boolean removeCatalogById(Long catalogId) {
        QueryWrapper<Dict> qw = new QueryWrapper<>();
        qw.eq("dict_model", MODEL_NOTE_CATALOG).eq("dict_key", String.valueOf(catalogId));
        return this.remove(qw);
    }

    @Override
    public Dict getById(Serializable id) {
        return getByCatalogId(id == null ? null : Long.valueOf(id.toString()));
    }

    @Override
    public boolean removeById(Serializable id) {
        return removeCatalogById(id == null ? null : Long.valueOf(id.toString()));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseExtra(String dictColor) {
        if (dictColor == null || dictColor.isEmpty()) return new HashMap<>();
        try {
            // dict_color 字段复用存 extra JSON
            return JSON.parseObject(dictColor, Map.class);
        } catch (Exception e) {
            return new HashMap<>();
        }
    }
}
