package com.oacloud.attendance.service.impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.attendance.entity.PlanContent;
import com.oacloud.attendance.mapper.PlanMapper;
import com.oacloud.attendance.service.PlanService;
import com.oacloud.common.result.PageResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工作计划服务实现 - 精简表适配
 * 主体：aoa_content content_type='plan'
 * extra JSON 存放：label(标签)、planSummary(计划总结)、planComment(计划评论)
 * 时间区间直接使用 aoa_content 原生列 start_time / end_time
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PlanServiceImpl implements PlanService {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /** extra 中承载的扩展字段 */
    private static final String[] EXTRA_KEYS = {"label", "planSummary", "planComment"};

    private final PlanMapper planMapper;

    @Override
    public PageResult<Map<String, Object>> getPlanPage(Page<PlanContent> page, Long userId, Long deptId,
                                                       String title, String typeKey, String statusKey,
                                                       String startDate, String endDate) {
        LambdaQueryWrapper<PlanContent> qw = new LambdaQueryWrapper<>();
        qw.eq(PlanContent::getContentType, PlanContent.CONTENT_TYPE);
        if (userId != null) qw.eq(PlanContent::getUserId, userId);
        if (deptId != null) qw.eq(PlanContent::getDeptId, deptId);
        if (notBlank(title)) qw.like(PlanContent::getTitle, title);
        if (notBlank(typeKey)) qw.eq(PlanContent::getTypeKey, typeKey);
        if (notBlank(statusKey)) qw.eq(PlanContent::getStatusKey, statusKey);

        LocalDateTime from = parseDateStart(startDate);
        LocalDateTime to = parseDateEnd(endDate);
        if (from != null) qw.ge(PlanContent::getStartTime, from);
        if (to != null) qw.le(PlanContent::getStartTime, to);

        qw.orderByDesc(PlanContent::getCreateTime);

        Page<PlanContent> p = planMapper.selectPage(page, qw);
        List<Map<String, Object>> records = new ArrayList<>();
        for (PlanContent plan : p.getRecords()) {
            records.add(toLegacyMap(plan));
        }
        return PageResult.of(records, p.getTotal(), p.getCurrent(), p.getSize());
    }

    @Override
    public List<Map<String, Object>> getUserPlans(Long userId) {
        LambdaQueryWrapper<PlanContent> qw = new LambdaQueryWrapper<>();
        qw.eq(PlanContent::getContentType, PlanContent.CONTENT_TYPE)
          .eq(PlanContent::getUserId, userId)
          .orderByDesc(PlanContent::getStartTime);
        List<Map<String, Object>> result = new ArrayList<>();
        for (PlanContent plan : planMapper.selectList(qw)) {
            result.add(toLegacyMap(plan));
        }
        return result;
    }

    @Override
    public Map<String, Object> getPlanById(Long planId) {
        PlanContent plan = planMapper.selectById(planId);
        if (plan == null) return null;
        return toLegacyMap(plan);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean addPlan(Map<String, Object> params) {
        PlanContent plan = new PlanContent();
        plan.setContentType(PlanContent.CONTENT_TYPE);
        plan.setTitle(getStr(params, "title"));
        plan.setContent(getStr(params, "planContent"));
        plan.setUserId(toLong(params.get("userId")));
        plan.setDeptId(toLong(params.get("deptId")));
        plan.setTypeKey(getStr(params, "typeKey") != null ? getStr(params, "typeKey") : getStr(params, "typeId"));
        plan.setStatusKey(getStr(params, "statusKey") != null ? getStr(params, "statusKey") : getStr(params, "statusId"));
        plan.setStartTime(parseDateTime(params.get("startTime")));
        plan.setEndTime(parseDateTime(params.get("endTime")));
        plan.setTop(toInt(params.get("top"), 0));
        plan.setCreateTime(LocalDateTime.now());
        plan.setUpdateTime(LocalDateTime.now());
        plan.setIsDeleted(0);

        JSONObject extra = new JSONObject();
        for (String k : EXTRA_KEYS) {
            if (params.get(k) != null) extra.put(k, params.get(k));
        }
        plan.setExtra(extra.toJSONString());

        return planMapper.insert(plan) > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updatePlan(Map<String, Object> params) {
        Long pid = toLong(params.get("planId"));
        if (pid == null) pid = toLong(params.get("contentId"));
        if (pid == null) return false;

        PlanContent plan = planMapper.selectById(pid);
        if (plan == null) return false;

        if (params.get("title") != null) plan.setTitle(params.get("title").toString());
        if (params.get("planContent") != null) plan.setContent(params.get("planContent").toString());
        if (params.get("deptId") != null) plan.setDeptId(toLong(params.get("deptId")));
        if (params.get("typeKey") != null) plan.setTypeKey(params.get("typeKey").toString());
        else if (params.get("typeId") != null) plan.setTypeKey(params.get("typeId").toString());
        if (params.get("statusKey") != null) plan.setStatusKey(params.get("statusKey").toString());
        else if (params.get("statusId") != null) plan.setStatusKey(params.get("statusId").toString());

        LocalDateTime st = parseDateTime(params.get("startTime"));
        if (st != null) plan.setStartTime(st);
        LocalDateTime et = parseDateTime(params.get("endTime"));
        if (et != null) plan.setEndTime(et);

        if (params.get("top") != null) plan.setTop(toInt(params.get("top"), 0));
        plan.setUpdateTime(LocalDateTime.now());

        // 合并 extra，保留未提交的旧值
        JSONObject extra = parseExtra(plan.getExtra());
        for (String k : EXTRA_KEYS) {
            if (params.containsKey(k)) extra.put(k, params.get(k));
        }
        plan.setExtra(extra.toJSONString());

        return planMapper.updateById(plan) > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deletePlan(Long planId) {
        return planMapper.deleteById(planId) > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean commentPlan(Long planId, String comment) {
        if (comment == null || comment.isBlank()) return false;
        PlanContent plan = planMapper.selectById(planId);
        if (plan == null) return false;

        JSONObject extra = parseExtra(plan.getExtra());
        String old = extra.getString("planComment");
        // 与原系统保持一致：评论累加追加
        extra.put("planComment", (old == null || old.isEmpty()) ? comment : old + comment);
        plan.setExtra(extra.toJSONString());
        plan.setUpdateTime(LocalDateTime.now());
        return planMapper.updateById(plan) > 0;
    }

    /* ==================== 内部辅助 ==================== */

    /** 将 aoa_content(plan) 转为前端需要的旧字段结构 Map */
    private Map<String, Object> toLegacyMap(PlanContent plan) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("planId", plan.getContentId());
        m.put("contentId", plan.getContentId());
        m.put("title", plan.getTitle());
        m.put("planContent", plan.getContent());
        m.put("userId", plan.getUserId());
        m.put("deptId", plan.getDeptId());
        m.put("typeId", plan.getTypeId());
        m.put("typeKey", plan.getTypeKey());
        m.put("statusId", plan.getStatusId());
        m.put("statusKey", plan.getStatusKey());
        m.put("top", plan.getTop());
        m.put("attachIds", plan.getAttachIds());
        m.put("startTime", plan.getStartTime() != null ? plan.getStartTime().toString() : null);
        m.put("endTime", plan.getEndTime() != null ? plan.getEndTime().toString() : null);
        m.put("createTime", plan.getCreateTime() != null ? plan.getCreateTime().toString() : null);
        m.put("updateTime", plan.getUpdateTime() != null ? plan.getUpdateTime().toString() : null);

        JSONObject ex = parseExtra(plan.getExtra());
        m.put("label", ex.getString("label"));
        m.put("planSummary", ex.getString("planSummary"));
        m.put("planComment", ex.getString("planComment"));
        return m;
    }

    private JSONObject parseExtra(String extra) {
        if (extra == null || extra.isBlank()) return new JSONObject();
        try {
            JSONObject o = JSON.parseObject(extra);
            return o != null ? o : new JSONObject();
        } catch (Exception e) {
            log.warn("工作计划 extra JSON 解析失败，已重置: {}", extra);
            return new JSONObject();
        }
    }

    private String getStr(Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v != null ? v.toString() : null;
    }

    private Long toLong(Object v) {
        if (v == null) return null;
        if (v instanceof Number) return ((Number) v).longValue();
        try {
            return Long.valueOf(v.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Integer toInt(Object v, int def) {
        Long l = toLong(v);
        return l != null ? l.intValue() : def;
    }

    private boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    /** 解析 "yyyy-MM-dd" 为当天 00:00:00 */
    private LocalDateTime parseDateStart(String date) {
        if (!notBlank(date)) return null;
        try {
            return LocalDate.parse(date.trim(), DATE_FMT).atStartOfDay();
        } catch (Exception e) {
            return null;
        }
    }

    /** 解析 "yyyy-MM-dd" 为当天 23:59:59 */
    private LocalDateTime parseDateEnd(String date) {
        if (!notBlank(date)) return null;
        try {
            return LocalDate.parse(date.trim(), DATE_FMT).atTime(23, 59, 59);
        } catch (Exception e) {
            return null;
        }
    }

    /** 兼容 "yyyy-MM-dd HH:mm:ss" / "yyyy-MM-ddTHH:mm:ss" / "yyyy-MM-dd" */
    private LocalDateTime parseDateTime(Object v) {
        if (v == null) return null;
        String s = v.toString().trim();
        if (s.isEmpty()) return null;
        try {
            return LocalDateTime.parse(s.replace(" ", "T"));
        } catch (Exception ignored) {
        }
        LocalDateTime d = parseDateStart(s);
        return d;
    }
}
