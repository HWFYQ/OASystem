package com.oacloud.notice.service.impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.oacloud.notice.entity.NoticeContent;
import com.oacloud.notice.entity.NoticeRel;
import com.oacloud.notice.mapper.NoticeContentMapper;
import com.oacloud.notice.mapper.NoticeRelMapper;
import com.oacloud.notice.service.NoticeService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 通知业务实现：主体存 aoa_content（content_type='notice'），
 * 已读关联存 aoa_rel（NOTICE_USER，read_flag），展示字段统一在 toLegacyMap 组装。
 */
// @Slf4j：Lombok 生成 log 日志对象
@Slf4j
// @Service：注册为业务 Bean；@RequiredArgsConstructor：构造器注入 final 字段
@Service
@RequiredArgsConstructor
public class NoticeServiceImpl extends ServiceImpl<NoticeContentMapper, NoticeContent> implements NoticeService {

    /** 通知主体 Mapper */
    private final NoticeContentMapper contentMapper;

    /** 通知-用户关联 Mapper（已读标记） */
    private final NoticeRelMapper relMapper;

    /**
     * 分页组合查询：标题/类型/状态/时间段/发布人条件任意叠加，并附带当前用户的已读标记。
     */
    @Override
    public IPage<Map<String, Object>> getNoticePage(Long current, Long size, String title, Long typeId,
                                                     Long statusId, String startDate, String endDate, Long userId) {
        LambdaQueryWrapper<NoticeContent> qw = new LambdaQueryWrapper<>();
        // 固定查公告类型，避免混入其他内容
        qw.eq(NoticeContent::getContentType, NoticeContent.NOTICE);
        if (title != null && !title.isEmpty()) qw.like(NoticeContent::getTitle, title);
        if (typeId != null) qw.eq(NoticeContent::getTypeKey, typeId.intValue());
        if (statusId != null) qw.eq(NoticeContent::getStatusKey, statusId.intValue());
        // 起止日期转成当天 00:00 / 23:59:59 的闭区间过滤
        LocalDateTime from = parseDateStart(startDate);
        LocalDateTime to = parseDateEnd(endDate);
        if (from != null) qw.ge(NoticeContent::getCreateTime, from);
        if (to != null) qw.le(NoticeContent::getCreateTime, to);
        if (userId != null) qw.eq(NoticeContent::getUserId, userId);
        // 最新发布的排前面
        qw.orderByDesc(NoticeContent::getCreateTime);
        Page<NoticeContent> p = page(new Page<>(current, size), qw);
        Page<Map<String, Object>> result = new Page<>(p.getCurrent(), p.getSize(), p.getTotal());
        List<Map<String, Object>> rows = new ArrayList<>();
        // 一次性批量取已读标记，避免逐条查询
        Map<Long, Integer> readMap = readFlags(p.getRecords(), userId);
        for (NoticeContent n : p.getRecords()) {
            Map<String, Object> row = toLegacyMap(n);
            Integer readFlag = readMap.get(n.getContentId());
            row.put("readFlag", readFlag);
            row.put("read", Objects.equals(readFlag, 1));
            row.put("isRead", Objects.equals(readFlag, 1));
            rows.add(row);
        }
        result.setRecords(rows);
        return result;
    }

    /** 通知详情（内部简易结构，extra 中的 noticeUrgent 一并取出） */
    @Override
    public NoticeContentResult getNoticeById(Long id) {
        NoticeContent n = getById(id);
        if (n == null) return null;
        NoticeContentResult r = new NoticeContentResult();
        r.noticeId = n.getContentId();
        r.noticeTitle = n.getTitle();
        r.noticeContent = n.getContent();
        r.noticeTime = n.getCreateTime();
        r.statusId = n.getStatusId();
        r.typeId = n.getTypeId();
        r.userId = n.getUserId();
        // extra JSON -> noticeUrgent
        r.noticeUrgent = extractUrgent(n.getExtra());
        return r;
    }

    /**
     * 发布通知：落公告主体 + 为每个目标用户建 NOTICE_USER 关联（默认未读），同一事务完成。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean publishNotice(Map<String, Object> np, List<Long> targetUserIds) {
        NoticeContent n = new NoticeContent();
        n.setContentType(NoticeContent.NOTICE);
        n.setTitle((String) np.get("noticeTitle"));
        n.setContent((String) np.get("noticeContent"));
        if (np.get("statusId") != null) n.setStatusId(Long.valueOf(np.get("statusId").toString()));
        if (np.get("typeId") != null) n.setTypeId(Long.valueOf(np.get("typeId").toString()));
        if (np.get("userId") != null) n.setUserId(Long.valueOf(np.get("userId").toString()));
        n.setCreateTime(LocalDateTime.now());
        n.setUpdateTime(LocalDateTime.now());
        n.setIsDeleted(0);
        // extra：紧急标记 + 系统通知扩展（noticeType/processId/bizType）。
        // 催办等系统消息靠 noticeType 让前端渲染专属标签、靠 processId 直接跳业务页。
        boolean hasExtra = np.get("noticeUrgent") != null || np.get("noticeType") != null
                || np.get("processId") != null || np.get("bizType") != null || np.get("jumpRoute") != null;
        if (hasExtra) {
            JSONObject ex = new JSONObject();
            try {
                Object prev = JSON.parse(n.getExtra());
                if (prev instanceof JSONObject) ex = (JSONObject) prev;
            } catch (Exception ignored) {}
            for (String key : new String[]{"noticeUrgent", "noticeType", "processId", "bizType", "jumpRoute"}) {
                if (np.get(key) != null) ex.put(key, np.get(key));
            }
            n.setExtra(ex.toJSONString());
        }
        int rows = contentMapper.insert(n);
        if (rows <= 0) return false;
        // 创建 NOTICE_USER 关联 (默认 read_flag=0 未读)
        if (targetUserIds != null && !targetUserIds.isEmpty()) {
            LocalDateTime now = LocalDateTime.now();
            for (Long uid : new HashSet<>(targetUserIds)) {
                NoticeRel rel = new NoticeRel();
                rel.setRelType(NoticeRel.TYPE_NOTICE_USER);
                rel.setSourceId(n.getContentId());
                rel.setTargetId(uid);
                rel.setReadFlag(0);
                rel.setStarFlag(0);
                rel.setTrashFlag(0);
                rel.setCreateTime(now);
                relMapper.insert(rel);
            }
        }
        return true;
    }

    /**
     * 更新通知：归属校验 → 按传入字段增量更新 → extra 中紧急标记维护。
     */
    @Override
    public boolean updateNotice(Map<String, Object> np, Long requesterId) {
        Long id = np.get("noticeId") != null ? Long.valueOf(np.get("noticeId").toString()) : null;
        if (id == null && np.get("contentId") != null) id = Long.valueOf(np.get("contentId").toString());
        if (id == null) return false;
        NoticeContent n = getById(id);
        if (n == null) return false;
        // 只能编辑自己发布的公告
        if (!Objects.equals(n.getUserId(), requesterId)) return false;
        if (np.get("noticeTitle") != null) n.setTitle(np.get("noticeTitle").toString());
        if (np.get("noticeContent") != null) n.setContent(np.get("noticeContent").toString());
        if (np.get("statusId") != null) n.setStatusId(Long.valueOf(np.get("statusId").toString()));
        if (np.get("typeId") != null) n.setTypeId(Long.valueOf(np.get("typeId").toString()));
        // 不允许修改发布人
        n.setUpdateTime(LocalDateTime.now());
        if (np.get("noticeUrgent") != null) {
            JSONObject ex = new JSONObject();
            try {
                Object prev = JSON.parse(n.getExtra());
                if (prev instanceof JSONObject) ex = (JSONObject) prev;
            } catch (Exception ignored) {}
            ex.put("noticeUrgent", np.get("noticeUrgent"));
            n.setExtra(ex.toJSONString());
        }
        return updateById(n);
    }

    /**
     * 删除通知：先级联删除关联记录，再物理删除公告主体，同一事务完成。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean removeNotice(Long id, Long requesterId) {
        NoticeContent n = getById(id);
        if (n == null) return false;
        // 只能删除自己发布的公告
        if (!Objects.equals(n.getUserId(), requesterId)) return false;
        // 删除关联
        LambdaQueryWrapper<NoticeRel> qw = new LambdaQueryWrapper<>();
        qw.eq(NoticeRel::getRelType, NoticeRel.TYPE_NOTICE_USER).eq(NoticeRel::getSourceId, id);
        relMapper.delete(qw);
        return contentMapper.deleteById(id) > 0;
    }

    /**
     * 用户通知列表（收到的 + 我发布的合并，最新在前），每条附带已读标记。
     */
    @Override
    public List<Map<String, Object>> getNoticeListForUser(Long userId, Long type) {
        // 1. 我是目标用户的通知
        Set<Long> noticeIds = new LinkedHashSet<>();
        if (userId != null) {
            LambdaQueryWrapper<NoticeRel> rqw = new LambdaQueryWrapper<>();
            rqw.eq(NoticeRel::getRelType, NoticeRel.TYPE_NOTICE_USER).eq(NoticeRel::getTargetId, userId);
            for (NoticeRel r : relMapper.selectList(rqw)) noticeIds.add(r.getSourceId());
        }
        // 2. 我发布的通知
        LambdaQueryWrapper<NoticeContent> qw = new LambdaQueryWrapper<>();
        qw.eq(NoticeContent::getContentType, NoticeContent.NOTICE);
        if (userId != null) qw.eq(NoticeContent::getUserId, userId);
        if (type != null) qw.eq(NoticeContent::getTypeKey, type.intValue());
        qw.orderByDesc(NoticeContent::getCreateTime);
        List<NoticeContent> published = list(qw);
        Set<Long> publishedIds = published.stream().map(NoticeContent::getContentId).collect(Collectors.toSet());
        noticeIds.addAll(publishedIds);
        // 合并并返回
        if (noticeIds.isEmpty()) return new ArrayList<>();
        List<NoticeContent> all = contentMapper.selectBatchIds(noticeIds);
        all.sort((a, b) -> {
            if (a.getCreateTime() == null) return 1;
            if (b.getCreateTime() == null) return -1;
            return b.getCreateTime().compareTo(a.getCreateTime());
        });
        // userId -> 未读/已读信息
        Map<Long, Integer> readMap = readFlags(all, userId);
        List<Map<String, Object>> res = new ArrayList<>();
        for (NoticeContent n : all) {
            Map<String, Object> m = toLegacyMap(n);
            Integer rf = readMap.get(n.getContentId());
            m.put("readFlag", rf);
            m.put("read", rf != null && rf == 1);
            m.put("isRead", rf != null && rf == 1);
            res.add(m);
        }
        return res;
    }

    /** 批量取当前用户在各通知上的已读标记（noticeId -> readFlag），一次查询避免 N+1 */
    private Map<Long, Integer> readFlags(List<NoticeContent> notices, Long userId) {
        Map<Long, Integer> readMap = new HashMap<>();
        if (userId == null || notices == null || notices.isEmpty()) return readMap;
        List<Long> noticeIds = notices.stream().map(NoticeContent::getContentId)
                .filter(Objects::nonNull).toList();
        if (noticeIds.isEmpty()) return readMap;
        LambdaQueryWrapper<NoticeRel> query = new LambdaQueryWrapper<>();
        query.eq(NoticeRel::getRelType, NoticeRel.TYPE_NOTICE_USER)
                .eq(NoticeRel::getTargetId, userId)
                .in(NoticeRel::getSourceId, noticeIds);
        for (NoticeRel relation : relMapper.selectList(query)) {
            readMap.put(relation.getSourceId(), relation.getReadFlag());
        }
        return readMap;
    }

    /**
     * 标记已读：无关联记录则补插一条 read_flag=1（兜底），有则更新标记。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean markAsRead(Long noticeId, Long userId) {
        if (noticeId == null || userId == null) return false;
        LambdaQueryWrapper<NoticeRel> qw = new LambdaQueryWrapper<>();
        qw.eq(NoticeRel::getRelType, NoticeRel.TYPE_NOTICE_USER)
          .eq(NoticeRel::getSourceId, noticeId)
          .eq(NoticeRel::getTargetId, userId);
        NoticeRel exist = relMapper.selectOne(qw);
        if (exist == null) {
            // insert 一条 read_flag=1
            NoticeRel r = new NoticeRel();
            r.setRelType(NoticeRel.TYPE_NOTICE_USER);
            r.setSourceId(noticeId);
            r.setTargetId(userId);
            r.setReadFlag(1);
            r.setStarFlag(0);
            r.setTrashFlag(0);
            r.setCreateTime(LocalDateTime.now());
            return relMapper.insert(r) > 0;
        }
        exist.setReadFlag(1);
        return relMapper.updateById(exist) > 0;
    }

    /**
     * 全部标记已读：LambdaUpdateWrapper 直接 UPDATE 未读记录为已读（一条 SQL 完成）。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean markAllAsRead(Long userId) {
        if (userId == null) return false;
        LambdaUpdateWrapper<NoticeRel> uw = new LambdaUpdateWrapper<>();
        uw.eq(NoticeRel::getRelType, NoticeRel.TYPE_NOTICE_USER)
          .eq(NoticeRel::getTargetId, userId)
          .ne(NoticeRel::getReadFlag, 1)
          .set(NoticeRel::getReadFlag, 1);
        return relMapper.update(null, uw) >= 0;
    }

    /**
     * 未读数统计：查未读关联记录后在内存按 noticeId 去重计数
     * （同一公告可能因补发产生多条关联记录，需按 distinct 计数）。
     */
    @Override
    public long getUnreadCount(Long userId) {
        if (userId == null) return 0;
        // 计算未读 = 目标用户是 userId 且 read_flag=0 的不同 noticeId 数量
        // select count(distinct source_id) from aoa_rel where rel_type='NOTICE_USER' and target_id=userId and read_flag=0
        LambdaQueryWrapper<NoticeRel> qw = new LambdaQueryWrapper<>();
        qw.eq(NoticeRel::getRelType, NoticeRel.TYPE_NOTICE_USER)
          .eq(NoticeRel::getTargetId, userId)
          .and(w -> w.eq(NoticeRel::getReadFlag, 0).or().isNull(NoticeRel::getReadFlag));
        List<NoticeRel> list = relMapper.selectList(qw);
        Set<Long> unique = new HashSet<>();
        for (NoticeRel r : list) if (r.getSourceId() != null) unique.add(r.getSourceId());
        return unique.size();
    }

    /* =================== 辅助 =================== */

    private Map<String, Object> toLegacyMap(NoticeContent n) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("noticeId", n.getContentId());
        m.put("contentId", n.getContentId());
        m.put("noticeTitle", n.getTitle());
        m.put("title", n.getTitle());
        m.put("noticeContent", n.getContent());
        m.put("content", n.getContent());
        m.put("noticeTime", n.getCreateTime());
        m.put("createTime", n.getCreateTime());
        m.put("updateTime", n.getUpdateTime());
        m.put("statusId", n.getStatusId());
        m.put("typeId", n.getTypeId());
        m.put("userId", n.getUserId());
        m.put("deptId", n.getDeptId());
        m.put("top", n.getTop());
        m.put("attachIds", n.getAttachIds());
        m.put("noticeUrgent", extractUrgent(n.getExtra()));
        return m;
    }

    private Boolean extractUrgent(String extraJson) {
        if (extraJson == null || extraJson.isEmpty()) return null;
        try {
            Object o = JSON.parse(extraJson);
            if (o instanceof JSONObject) {
                Object v = ((JSONObject) o).get("noticeUrgent");
                if (v == null) return null;
                return Boolean.valueOf(v.toString());
            }
        } catch (Exception ignored) {}
        return null;
    }

    private LocalDateTime parseDateStart(String date) {
        if (date == null || date.isBlank()) return null;
        try {
            return LocalDate.parse(date.trim()).atStartOfDay();
        } catch (Exception ignored) {
            return null;
        }
    }

    private LocalDateTime parseDateEnd(String date) {
        if (date == null || date.isBlank()) return null;
        try {
            return LocalDate.parse(date.trim()).atTime(23, 59, 59);
        } catch (Exception ignored) {
            return null;
        }
    }
}
