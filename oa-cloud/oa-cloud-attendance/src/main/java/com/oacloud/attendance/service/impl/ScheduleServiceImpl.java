package com.oacloud.attendance.service.impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.attendance.entity.RelEntity;
import com.oacloud.attendance.entity.ScheduleContent;
import com.oacloud.attendance.mapper.RelMapper;
import com.oacloud.attendance.mapper.ScheduleMapper;
import com.oacloud.attendance.service.ScheduleService;
import com.oacloud.common.result.PageResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 日程管理服务实现 - 精简表适配
 * 日程主体：aoa_content content_type='schedule'
 * 参与人：aoa_rel rel_type='SCHEDULE_USER' source_id=content_id target_id=user_id
 * extra JSON 存放：startTime, endTime, location, uri, remind, scheduleDescribe, miaoshu
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ScheduleServiceImpl implements ScheduleService {

    private final ScheduleMapper scheduleMapper;
    private final RelMapper relMapper;

    @Override
    public PageResult<Map<String, Object>> getSchedulePage(Page<ScheduleContent> page, Long userId, Long deptId,
                                                           String title, String startDate, String endDate) {
        LambdaQueryWrapper<ScheduleContent> qw = new LambdaQueryWrapper<>();
        qw.in(ScheduleContent::getContentType, ScheduleContent.CONTENT_TYPE, "schedule");
        if (userId != null) qw.eq(ScheduleContent::getUserId, userId);
        if (deptId != null) qw.eq(ScheduleContent::getDeptId, deptId);
        if (title != null && !title.isEmpty()) qw.like(ScheduleContent::getTitle, title);
        qw.orderByDesc(ScheduleContent::getCreateTime);

        Page<ScheduleContent> p = scheduleMapper.selectPage(page, qw);
        List<Map<String, Object>> records = new ArrayList<>();
        for (ScheduleContent s : p.getRecords()) {
            records.add(toLegacyMap(s));
        }
        return PageResult.of(records, p.getTotal(), p.getCurrent(), p.getSize());
    }

    @Override
    public List<Map<String, Object>> getUserSchedules(Long userId) {
        // 1. 我创建的日程
        LambdaQueryWrapper<ScheduleContent> qw = new LambdaQueryWrapper<>();
        qw.in(ScheduleContent::getContentType, ScheduleContent.CONTENT_TYPE, "schedule")
          .eq(ScheduleContent::getUserId, userId);
        List<ScheduleContent> created = scheduleMapper.selectList(qw);

        // 2. 我参与的日程（aoa_rel SCHEDULE_USER target_id=userId）
        LambdaQueryWrapper<RelEntity> rqw = new LambdaQueryWrapper<>();
        rqw.eq(RelEntity::getRelType, RelEntity.TYPE_SCHEDULE_USER)
           .eq(RelEntity::getTargetId, userId);
        List<RelEntity> rels = relMapper.selectList(rqw);
        if (!rels.isEmpty()) {
            List<Long> contentIds = rels.stream().map(RelEntity::getSourceId).distinct().collect(Collectors.toList());
            LambdaQueryWrapper<ScheduleContent> pqw = new LambdaQueryWrapper<>();
            pqw.in(ScheduleContent::getContentType, ScheduleContent.CONTENT_TYPE, "schedule")
               .in(ScheduleContent::getContentId, contentIds);
            List<ScheduleContent> participated = scheduleMapper.selectList(pqw);
            // 合并并去重
            Set<Long> added = new HashSet<>();
            for (ScheduleContent c : created) added.add(c.getContentId());
            for (ScheduleContent c : participated) {
                if (!added.contains(c.getContentId())) {
                    created.add(c);
                    added.add(c.getContentId());
                }
            }
        }

        created.sort(Comparator.comparing(ScheduleContent::getCreateTime,
                Comparator.nullsLast(Comparator.reverseOrder())));
        List<Map<String, Object>> result = new ArrayList<>();
        for (ScheduleContent s : created) {
            result.add(toLegacyMap(s));
        }
        return result;
    }

    @Override
    public Map<String, Object> getScheduleById(Long scheduleId) {
        ScheduleContent s = scheduleMapper.selectById(scheduleId);
        if (s == null) return null;
        Map<String, Object> detail = toLegacyMap(s);
        detail.put("participants", getScheduleUsers(scheduleId));
        return detail;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean addSchedule(Map<String, Object> params, List<Long> userIds) {
        ScheduleContent s = new ScheduleContent();
        s.setContentType(ScheduleContent.CONTENT_TYPE);
        s.setTitle(getStr(params, "title"));
        s.setContent(getStr(params, "content"));
        if (params.get("userId") != null) s.setUserId(Long.valueOf(params.get("userId").toString()));
        if (params.get("deptId") != null) s.setDeptId(Long.valueOf(params.get("deptId").toString()));
        if (params.get("statusId") != null) s.setStatusKey(Integer.valueOf(params.get("statusId").toString()));
        if (params.get("typeId") != null) s.setTypeKey(Integer.valueOf(params.get("typeId").toString()));
        s.setCreateTime(LocalDateTime.now());
        s.setUpdateTime(LocalDateTime.now());
        s.setIsDeleted(0);

        // 额外字段 -> extra JSON
        JSONObject extra = new JSONObject();
        if (params.get("startTime") != null) extra.put("startTime", params.get("startTime"));
        if (params.get("endTime") != null) extra.put("endTime", params.get("endTime"));
        if (params.get("scheduleTime") != null) extra.put("scheduleTime", params.get("scheduleTime"));
        if (params.get("scheduleDescribe") != null) extra.put("scheduleDescribe", params.get("scheduleDescribe"));
        if (params.get("miaoshu") != null) extra.put("miaoshu", params.get("miaoshu"));
        if (params.get("uri") != null) extra.put("uri", params.get("uri"));
        if (params.get("location") != null) extra.put("location", params.get("location"));
        if (params.get("Rremind") != null) extra.put("Rremind", params.get("Rremind"));
        if (params.get("remind") != null) extra.put("remind", params.get("remind"));
        s.setExtra(extra.toJSONString());

        int rows = scheduleMapper.insert(s);
        if (rows <= 0) return false;

        saveParticipants(s.getContentId(), s.getUserId(), userIds,
                params.get("Rremind") != null ? Boolean.valueOf(params.get("Rremind").toString()) : false);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateSchedule(Map<String, Object> params, List<Long> userIds) {
        Long sid = params.get("scheduleId") != null ? Long.valueOf(params.get("scheduleId").toString()) : null;
        if (sid == null) sid = params.get("contentId") != null ? Long.valueOf(params.get("contentId").toString()) : null;
        if (sid == null) return false;
        ScheduleContent s = scheduleMapper.selectById(sid);
        if (s == null) return false;

        if (params.get("title") != null) s.setTitle(params.get("title").toString());
        if (params.get("content") != null) s.setContent(params.get("content").toString());
        if (params.get("deptId") != null) s.setDeptId(Long.valueOf(params.get("deptId").toString()));
        if (params.get("statusId") != null) s.setStatusKey(Integer.valueOf(params.get("statusId").toString()));
        if (params.get("typeId") != null) s.setTypeKey(Integer.valueOf(params.get("typeId").toString()));
        s.setUpdateTime(LocalDateTime.now());

        // 合并 extra
        JSONObject extra;
        try {
            extra = JSON.parseObject(s.getExtra());
            if (extra == null) extra = new JSONObject();
        } catch (Exception e) { extra = new JSONObject(); }
        String[] extraKeys = {"startTime","endTime","scheduleTime","scheduleDescribe","miaoshu","uri","location","Rremind","remind"};
        for (String k : extraKeys) {
            if (params.containsKey(k)) extra.put(k, params.get(k));
        }
        s.setExtra(extra.toJSONString());

        int rows = scheduleMapper.updateById(s);
        if (rows > 0 && userIds != null) {
            // 删旧关联
            LambdaQueryWrapper<RelEntity> dqw = new LambdaQueryWrapper<>();
            dqw.eq(RelEntity::getRelType, RelEntity.TYPE_SCHEDULE_USER).eq(RelEntity::getSourceId, sid);
            relMapper.delete(dqw);
            saveParticipants(sid, s.getUserId(), userIds,
                    params.get("Rremind") != null ? Boolean.valueOf(params.get("Rremind").toString()) : false);
        }
        return rows > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteSchedule(Long scheduleId) {
        LambdaQueryWrapper<RelEntity> dqw = new LambdaQueryWrapper<>();
        dqw.eq(RelEntity::getRelType, RelEntity.TYPE_SCHEDULE_USER).eq(RelEntity::getSourceId, scheduleId);
        relMapper.delete(dqw);
        return scheduleMapper.deleteById(scheduleId) > 0;
    }

    @Override
    public List<Map<String, Object>> getScheduleUsers(Long scheduleId) {
        LambdaQueryWrapper<RelEntity> qw = new LambdaQueryWrapper<>();
        qw.eq(RelEntity::getRelType, RelEntity.TYPE_SCHEDULE_USER).eq(RelEntity::getSourceId, scheduleId);
        List<RelEntity> list = relMapper.selectList(qw);
        List<Map<String, Object>> result = new ArrayList<>();
        for (RelEntity r : list) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.getRelId());
            m.put("scheduleId", r.getSourceId());
            m.put("userId", r.getTargetId());
            m.put("user_name", null);
            m.put("user_realname", null);
            m.put("readTime", null);
            // remind 从 extra 取
            try {
                JSONObject ex = JSON.parseObject(r.getExtra());
                if (ex != null) m.put("remind", ex.getBoolean("remind"));
            } catch (Exception ignored) {}
            result.add(m);
        }
        return result;
    }

    /* ==================== 内部辅助 ==================== */

    private void saveParticipants(Long scheduleId, Long creatorId, List<Long> userIds, boolean remind) {
        Set<Long> set = new HashSet<>();
        if (userIds != null) set.addAll(userIds);
        if (creatorId != null) set.add(creatorId);
        LocalDateTime now = LocalDateTime.now();
        for (Long uid : set) {
            RelEntity r = new RelEntity();
            r.setRelType(RelEntity.TYPE_SCHEDULE_USER);
            r.setSourceId(scheduleId);
            r.setTargetId(uid);
            r.setReadFlag(0);
            r.setStarFlag(0);
            r.setTrashFlag(0);
            r.setCreateTime(now);
            JSONObject ex = new JSONObject();
            ex.put("remind", remind);
            r.setExtra(ex.toJSONString());
            relMapper.insert(r);
        }
    }

    /** 将 aoa_content(schedule) 转为前端需要的旧字段结构 Map */
    private Map<String, Object> toLegacyMap(ScheduleContent s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("scheduleId", s.getContentId());
        m.put("contentId", s.getContentId());
        m.put("title", s.getTitle());
        m.put("content", s.getContent());
        m.put("userId", s.getUserId());
        m.put("deptId", s.getDeptId());
        m.put("statusId", s.getStatusKey() != null ? s.getStatusKey().longValue() : null);
        m.put("typeId", s.getTypeKey() != null ? s.getTypeKey().longValue() : null);
        m.put("top", s.getTop());
        m.put("attachIds", s.getAttachIds());
        m.put("createTime", s.getCreateTime() != null ? s.getCreateTime().toString() : null);
        m.put("updateTime", s.getUpdateTime() != null ? s.getUpdateTime().toString() : null);
        // 兼容旧关联字段
        m.put("user_name", null);
        m.put("user_realname", null);
        m.put("dept_name", null);
        // 解析 extra JSON -> 旧 ScheduleList 字段
        try {
            JSONObject ex = JSON.parseObject(s.getExtra());
            if (ex != null) {
                m.put("startTime", ex.get("startTime"));
                m.put("endTime", ex.get("endTime"));
                m.put("scheduleTime", ex.get("scheduleTime"));
                m.put("scheduleDescribe", ex.get("scheduleDescribe"));
                m.put("miaoshu", ex.get("miaoshu"));
                m.put("uri", ex.get("uri"));
                m.put("location", ex.get("location"));
                m.put("Rremind", ex.get("Rremind") != null ? ex.getBoolean("Rremind")
                        : (ex.get("remind") != null ? ex.getBoolean("remind") : false));
            }
        } catch (Exception ignored) {}
        return m;
    }

    private String getStr(Map<String, Object> m, String key) {
        return m.get(key) != null ? m.get(key).toString() : null;
    }
}
