package com.oacloud.biz.service.impl;

import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.oacloud.biz.entity.BizForm;
import com.oacloud.biz.entity.BizFormMeta;
import com.oacloud.biz.entity.BizProcessLink;
import com.oacloud.biz.mapper.BizFormMapper;
import com.oacloud.biz.mapper.BizFormMetaMapper;
import com.oacloud.biz.mapper.BizProcessLinkMapper;
import com.oacloud.biz.service.BizFormService;
import com.oacloud.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 业务单据总线实现
 *
 * <p>职责：单据类型注册表维护、单据创建（编号生成）、单据与流程的绑定/状态回写。
 * 展示所需的类型中文名、状态名等统一在这里组装后返回。</p>
 */
// @Slf4j：Lombok 生成 log 日志对象
@Slf4j
// @Service：注册为业务 Bean
@Service
// @RequiredArgsConstructor：为 final 字段生成构造器注入
@RequiredArgsConstructor
public class BizFormServiceImpl implements BizFormService {

    /** 单据主表 Mapper */
    private final BizFormMapper formMapper;

    /** 单据类型注册表 Mapper */
    private final BizFormMetaMapper metaMapper;

    /** 单据-流程关联表 Mapper */
    private final BizProcessLinkMapper linkMapper;

    /** JdbcTemplate：编号流水统计、按流程反查等跨表简单查询 */
    private final JdbcTemplate jdbcTemplate;

    /** 单据编号中的年月段格式（yyyyMM），按月归零流水 */
    private static final DateTimeFormatter YM = DateTimeFormatter.ofPattern("yyyyMM");

    /** 查询启用中的单据类型列表（按注册顺序升序） */
    @Override
    public List<BizFormMeta> listMeta() {
        return metaMapper.selectList(new LambdaQueryWrapper<BizFormMeta>()
                .eq(BizFormMeta::getStatus, 1)
                .orderByAsc(BizFormMeta::getMetaId));
    }

    /** 按类型编码查单据类型，编码为空或不存在返回 null */
    @Override
    public BizFormMeta getMeta(String bizType) {
        if (bizType == null || bizType.isBlank()) return null;
        return metaMapper.selectOne(new LambdaQueryWrapper<BizFormMeta>()
                .eq(BizFormMeta::getBizType, bizType));
    }

    /**
     * 注册新单据类型：校验必填项与 bizType 唯一性后落库。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public BizFormMeta createMeta(BizFormMeta meta) {
        if (meta == null || meta.getBizType() == null || meta.getBizType().isBlank()) {
            throw new BusinessException("单据类型编码不能为空");
        }
        if (getMeta(meta.getBizType()) != null) {
            throw new BusinessException("单据类型已存在：" + meta.getBizType());
        }
        if (meta.getCodePrefix() == null || meta.getCodePrefix().isBlank()) {
            throw new BusinessException("编号前缀不能为空");
        }
        if (meta.getProcessType() == null || meta.getProcessType().isBlank()) {
            throw new BusinessException("绑定流程类型不能为空");
        }
        if (meta.getStatus() == null) meta.setStatus(1);
        if (meta.getCreateTime() == null) meta.setCreateTime(new java.util.Date());
        meta.setMetaId(null);
        metaMapper.insert(meta);
        log.info("注册单据类型 bizType={} processType={}", meta.getBizType(), meta.getProcessType());
        return meta;
    }

    /**
     * 修改单据类型：bizType 编码不可改（流程引擎契约），其余配置字段可更新。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public BizFormMeta updateMeta(BizFormMeta meta) {
        if (meta == null || meta.getBizType() == null || meta.getBizType().isBlank()) {
            throw new BusinessException("单据类型编码不能为空");
        }
        BizFormMeta db = getMeta(meta.getBizType());
        if (db == null) throw new BusinessException("单据类型不存在：" + meta.getBizType());
        // bizType 是主键外的唯一键且被流程引擎引用，不允许修改
        meta.setBizType(db.getBizType());
        meta.setMetaId(db.getMetaId());
        metaMapper.updateById(meta);
        return getMeta(meta.getBizType());
    }

    /**
     * 停用单据类型：status 置 0 的逻辑停用，历史单据仍可追溯。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void disableMeta(String bizType) {
        BizFormMeta db = getMeta(bizType);
        if (db == null) throw new BusinessException("单据类型不存在：" + bizType);
        BizFormMeta upd = new BizFormMeta();
        upd.setMetaId(db.getMetaId());
        upd.setStatus(0);
        metaMapper.updateById(upd);
        log.info("停用单据类型 bizType={}", bizType);
    }

    /**
     * 创建单据：校验类型注册 → 生成编号 → 落库，初始状态 DRAFT（草稿）。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public BizForm createForm(String bizType, String title, BigDecimal amount,
                              Long projectId, Long applicantId, Map<String, Object> formData) {
        // 未注册的类型直接拒绝，保证所有单据都在注册表管控之下
        BizFormMeta meta = getMeta(bizType);
        if (meta == null) throw new BusinessException("未注册的单据类型：" + bizType);

        BizForm form = new BizForm();
        form.setBizType(bizType);
        // 单据编号由后端按"前缀+年月+流水"生成，调用方不传
        form.setBizCode(nextCode(meta.getCodePrefix()));
        // 标题缺省用类型名称
        form.setTitle(title == null || title.isBlank() ? meta.getBizName() : title);
        form.setAmount(amount == null ? BigDecimal.ZERO : amount);
        form.setProjectId(projectId);
        form.setApplicantId(applicantId);
        // 申请人部门由后端查询补齐
        form.setDeptId(queryDept(applicantId));
        form.setStatus("DRAFT");
        // 表单数据快照序列化为 JSON 存储
        form.setFormData(formData == null ? null : JSON.toJSONString(formData));
        form.setVersion(0);
        form.setCreateBy(applicantId);
        form.setCreateTime(new java.util.Date());
        formMapper.insert(form);
        log.info("创建单据 bizType={} bizId={} code={}", bizType, form.getBizId(), form.getBizCode());
        return form;
    }

    /** 单据详情（含表单数据 JSON 解析） */
    @Override
    public Map<String, Object> detail(Long bizId) {
        BizForm form = formMapper.selectById(bizId);
        if (form == null) return null;
        return toMap(form);
    }

    /** 我发起的单据（可按类型过滤，按单据ID倒序） */
    @Override
    public List<Map<String, Object>> myForms(Long applicantId, String bizType) {
        LambdaQueryWrapper<BizForm> qw = new LambdaQueryWrapper<BizForm>()
                .eq(BizForm::getApplicantId, applicantId)
                .orderByDesc(BizForm::getBizId);
        if (bizType != null && !bizType.isBlank()) qw.eq(BizForm::getBizType, bizType);
        List<Map<String, Object>> list = new java.util.ArrayList<>();
        for (BizForm f : formMapper.selectList(qw)) list.add(toMap(f));
        return list;
    }

    /** 项目单据流水：按项目查询单据，可按类型过滤 */
    @Override
    public List<Map<String, Object>> formsByProject(Long projectId, String bizType) {
        LambdaQueryWrapper<BizForm> qw = new LambdaQueryWrapper<BizForm>()
                .eq(BizForm::getProjectId, projectId)
                .orderByDesc(BizForm::getBizId);
        if (bizType != null && !bizType.isBlank()) qw.eq(BizForm::getBizType, bizType);
        List<Map<String, Object>> list = new java.util.ArrayList<>();
        for (BizForm f : formMapper.selectList(qw)) list.add(toMap(f));
        return list;
    }

    /**
     * 绑定流程并置为审批中（流程服务在单据发起审批时回调）：
     * 主表写 processId + 状态 APPROVING，关联表插入 ACTIVE 记录。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void bindProcess(String bizType, Long bizId, Long processId) {
        BizForm form = formMapper.selectById(bizId);
        if (form == null) throw new BusinessException("单据不存在：" + bizId);
        // 主表：记录流程ID并把状态推到"审批中"
        form.setProcessId(processId);
        form.setStatus("APPROVING");
        formMapper.updateById(form);

        // 关联表：插入单据-流程绑定记录
        BizProcessLink link = new BizProcessLink();
        link.setBizType(bizType);
        link.setBizId(bizId);
        link.setProcessId(processId);
        link.setStatus("ACTIVE");
        link.setCreateTime(new java.util.Date());
        linkMapper.insert(link);
    }

    /**
     * 审批回调回写单据状态：通过 → 单据 APPROVED + 关联记录 FINISHED，否则 CANCELLED。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateStatus(Long bizId, String status) {
        BizForm form = formMapper.selectById(bizId);
        if (form == null) return;
        form.setStatus(status);
        formMapper.updateById(form);
        linkMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<BizProcessLink>()
                .eq(BizProcessLink::getBizId, bizId)
                .set(BizProcessLink::getStatus, "FINISHED".equals(status) || "APPROVED".equals(status) ? "FINISHED" : "CANCELLED"));
    }

    /** 单据列表：类型/状态均可选过滤（eq 的 boolean 首参表示"条件成立才拼接"） */
    @Override
    public List<BizForm> listByType(String bizType, String status) {
        LambdaQueryWrapper<BizForm> qw = new LambdaQueryWrapper<BizForm>()
                .eq(bizType != null && !bizType.isBlank(), BizForm::getBizType, bizType)
                .eq(status != null && !status.isBlank(), BizForm::getStatus, status)
                .orderByDesc(BizForm::getBizId);
        return formMapper.selectList(qw);
    }

    /** 按流程ID反查单据：先从关联表取最新一条 bizId，再查单据详情 */
    @Override
    public Map<String, Object> detailByProcess(Long processId) {
        if (processId == null) return null;
        List<Long> ids = jdbcTemplate.query(
                "SELECT biz_id FROM aoa_biz_process_link WHERE process_id = ? ORDER BY link_id DESC",
                (rs, row) -> rs.getLong(1), processId);
        return ids.isEmpty() ? null : detail(ids.get(0));
    }

    /* ==================== 私有工具 ==================== */

    /** 编号规则：前缀 + yyyyMM + 四位流水（按月归零） */
    private String nextCode(String prefix) {
        String ym = LocalDate.now().format(YM);
        String like = prefix + ym + "%";
        Integer cnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM aoa_biz_form WHERE biz_code LIKE ?", Integer.class, like);
        int seq = (cnt == null ? 0 : cnt) + 1;
        return String.format("%s%s%04d", prefix, ym, seq);
    }

    /** 查询用户所属部门ID，查询失败或用户无部门返回 null */
    private Long queryDept(Long userId) {
        if (userId == null) return null;
        try {
            return jdbcTemplate.queryForObject("SELECT dept_id FROM aoa_user WHERE user_id = ?", Long.class, userId);
        } catch (Exception e) {
            return null;
        }
    }

    /** 实体 -> 前端 Map：formData 的 JSON 字符串解析为对象返回，解析失败降级为原字符串 */
    private Map<String, Object> toMap(BizForm f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("bizId", f.getBizId());
        m.put("bizType", f.getBizType());
        m.put("bizCode", f.getBizCode());
        m.put("title", f.getTitle());
        m.put("amount", f.getAmount());
        m.put("status", f.getStatus());
        m.put("projectId", f.getProjectId());
        m.put("applicantId", f.getApplicantId());
        m.put("deptId", f.getDeptId());
        m.put("processId", f.getProcessId());
        m.put("createTime", f.getCreateTime());
        if (f.getFormData() != null && !f.getFormData().isBlank()) {
            try {
                m.put("formData", JSON.parseObject(f.getFormData()));
            } catch (Exception ignored) {
                m.put("formData", f.getFormData());
            }
        }
        return m;
    }
}
