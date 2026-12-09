package com.oacloud.rdm.service;

import com.alibaba.fastjson2.JSON;
import com.oacloud.api.process.ProcessClient;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.R;
import com.oacloud.rdm.support.RdmCode;
import com.oacloud.rdm.support.RdmHtml;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 需求变更单。
 *
 * <p>需求一旦走到开发/测试/完成，正文与计划完成时间就不能随手改了
 * （直接改等于绕过评审与测试结论）。要改就开变更单，产品负责人与技术负责人确认后再生效，
 * 整个过程落进需求活动记录。</p>
 *
 * <p>这里没有复用 {@link RdmApprovalService#start}：审批总线的对账要回调到本服务，
 * 本服务再依赖它就会形成构造循环，所以自己建单据 + 起流程，逻辑与总线保持一致。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmRequirementChangeService {

    private static final String BIZ_TYPE = "rdm_req_change";
    private static final int PROCESS_DONE = 5;
    private static final int PROCESS_REJECTED = 4;

    /** 可变更的字段（其它字段如迭代、负责人暂不纳入，避免把范围扩太大） */
    private static final Map<String, String> FIELDS = Map.of(
            "title", "title",
            "description", "description",
            "criteria", "criteria",
            "planFinish", "plan_finish",
            "iterationId", "iteration_id");

    private final JdbcTemplate jdbcTemplate;
    private final ProcessClient processClient;
    private final RdmCode code;
    private final RdmRequirementService requirementService;
    private final RdmNotifyService notify;

    /* ============================== 查询 ============================== */

    public List<Map<String, Object>> list(Long requirementId, String status) {
        StringBuilder sql = new StringBuilder("""
                SELECT c.*, r.req_code, r.title AS req_title, u.user_realname AS apply_name,
                       a.user_realname AS approve_name
                FROM rdm_requirement_change c
                JOIN rdm_requirement r ON r.requirement_id = c.requirement_id
                LEFT JOIN aoa_user u ON u.user_id = c.apply_by
                LEFT JOIN aoa_user a ON a.user_id = c.approved_by
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (requirementId != null) { sql.append(" AND c.requirement_id = ?"); args.add(requirementId); }
        if (status != null && !status.isBlank()) { sql.append(" AND c.status = ?"); args.add(status); }
        sql.append(" ORDER BY c.change_id DESC");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    public Map<String, Object> detail(Long changeId) {
        Map<String, Object> res = new LinkedHashMap<>();
        Map<String, Object> c = requireRow(changeId);
        res.put("change", c);
        res.put("requirement", jdbcTemplate.queryForMap(
                "SELECT requirement_id, req_code, title, status, project_id FROM rdm_requirement WHERE requirement_id = ?",
                lng(c.get("requirement_id"))));
        return res;
    }

    /* ============================== 创建 / 提交 ============================== */

    /** 新建变更单（草稿）：保存变更前快照与变更后内容 */
    @Transactional(rollbackFor = Exception.class)
    public Long create(Long requirementId, Long userId, Map<String, Object> p) {
        Map<String, Object> req = jdbcTemplate.queryForMap(
                "SELECT * FROM rdm_requirement WHERE requirement_id = ?", requirementId);
        Map<String, Object> newContent = new LinkedHashMap<>();
        for (String field : FIELDS.keySet()) {
            Object v = p.get(field);
            if (v == null || String.valueOf(v).isBlank()) continue;
            newContent.put(field, String.valueOf(v).trim());
        }
        if (newContent.isEmpty()) throw new BusinessException("请填写变更后的内容");
        String changeCode = code.next("rdm_requirement_change", "change_code", "CHG", true);
        jdbcTemplate.update("""
                INSERT INTO rdm_requirement_change (change_code, requirement_id, project_id, change_type, reason,
                        impact_scope, impact_schedule, old_content, new_content, status, apply_by)
                VALUES (?,?,?,?,?,?,?,?,?,'DRAFT',?)
                """,
                changeCode, requirementId, lng(req.get("project_id")),
                p.get("changeType") == null ? "SCOPE" : String.valueOf(p.get("changeType")),
                str(p.get("reason")), str(p.get("impactScope")), str(p.get("impactSchedule")),
                JSON.toJSONString(snapshot(req)), JSON.toJSONString(newContent), userId);
        return jdbcTemplate.queryForObject(
                "SELECT change_id FROM rdm_requirement_change WHERE change_code = ?", Long.class, changeCode);
    }

    /**
     * 提交审批：建单据 → 起流程 → 变更单转审批中。
     * 不开事务，原因同需求评审：单据必须先提交，流程服务才能回写同一行。
     */
    public Map<String, Object> submit(Long changeId, Long userId) {
        Map<String, Object> c = requireRow(changeId);
        if (!"DRAFT".equals(str(c.get("status")))) throw new BusinessException("该变更单已提交，请勿重复操作");
        Map<String, Object> req = jdbcTemplate.queryForMap(
                "SELECT requirement_id, req_code, title, project_id FROM rdm_requirement WHERE requirement_id = ?",
                lng(c.get("requirement_id")));

        String bizCode = code.next("aoa_biz_form", "biz_code", "CHG", false);
        String title = str(req.get("req_code")) + " " + str(req.get("title")) + " 需求变更";
        Map<String, Object> formData = Map.of(
                "changeId", changeId,
                "requirementId", lng(c.get("requirement_id")),
                "reqCode", str(req.get("req_code")),
                "title", str(req.get("title")),
                "changeType", str(c.get("change_type")),
                "reason", str(c.get("reason")));
        jdbcTemplate.update("""
                INSERT INTO aoa_biz_form (biz_type, biz_code, title, amount, status, project_id, applicant_id, dept_id, form_data, version, create_by)
                VALUES (?,?,?,0,'APPROVING',?,?,?,?,0,?)
                """, BIZ_TYPE, bizCode, title, lng(req.get("project_id")), userId,
                deptIdOf(userId), JSON.toJSONString(formData), userId);
        Long bizId = jdbcTemplate.queryForObject(
                "SELECT biz_id FROM aoa_biz_form WHERE biz_code = ?", Long.class, bizCode);

        Map<String, Object> startParams = new LinkedHashMap<>();
        startParams.put("bizType", BIZ_TYPE);
        startParams.put("bizId", bizId);
        startParams.put("projectId", lng(req.get("project_id")));
        startParams.put("userId", userId);
        startParams.put("title", title);
        startParams.put("amount", BigDecimal.ZERO);
        startParams.put("formData", formData);
        R<Map<String, Object>> r;
        try {
            r = processClient.startBizProcess(startParams);
        } catch (Exception e) {
            jdbcTemplate.update("DELETE FROM aoa_biz_form WHERE biz_id = ?", bizId);
            throw e;
        }
        if (r == null || r.getData() == null) {
            jdbcTemplate.update("DELETE FROM aoa_biz_form WHERE biz_id = ?", bizId);
            throw new BusinessException("发起变更审批失败" + (r == null ? "" : "：" + r.getMsg()));
        }
        Long processId = lng(r.getData().get("processId"));
        jdbcTemplate.update("UPDATE aoa_biz_form SET process_id = ? WHERE biz_id = ?", processId, bizId);
        jdbcTemplate.update(
                "INSERT INTO aoa_biz_process_link (biz_type, biz_id, process_id, status) VALUES (?,?,?,'ACTIVE')",
                BIZ_TYPE, bizId, processId);
        jdbcTemplate.update("UPDATE rdm_requirement_change SET status = 'APPROVING', process_id = ? WHERE change_id = ?",
                processId, changeId);
        return Map.of("changeId", changeId, "processId", processId, "bizId", bizId);
    }

    /** 草稿可直接作废 */
    @Transactional(rollbackFor = Exception.class)
    public void cancel(Long changeId, Long userId) {
        Map<String, Object> c = requireRow(changeId);
        if (!"DRAFT".equals(str(c.get("status")))) throw new BusinessException("只有草稿状态可以作废");
        jdbcTemplate.update("DELETE FROM rdm_requirement_change WHERE change_id = ?", changeId);
    }

    /* ============================== 审批 ============================== */

    /**
     * 在需求详情页直接审批变更单（不用跑到流程中心）。
     * 先推进流程，流程走到终态当场生效——这样在详情页点完就能看到需求已改。
     */
    public void review(Long changeId, Long userId, boolean pass, String advice) {
        Map<String, Object> c = requireRow(changeId);
        if (!"APPROVING".equals(str(c.get("status")))) throw new BusinessException("变更单不在审批中");
        Long processId = lng(c.get("process_id"));
        if (processId == null) throw new BusinessException("变更单没有关联流程，无法审批");

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("result", pass ? "pass" : "reject");
        params.put("advice", advice == null ? "" : advice);
        R<Void> r = processClient.reviewProcessAs(userId, processId, params);
        if (r == null || r.getCode() == null || r.getCode() != 200) {
            throw new BusinessException("流程审批失败" + (r == null ? "" : "：" + r.getMsg()));
        }
        Integer statusKey = jdbcTemplate.queryForObject(
                "SELECT status_key FROM aoa_process WHERE process_id = ?", Integer.class, processId);
        if (statusKey != null && statusKey == PROCESS_DONE) approve(changeId);
        else if (statusKey != null && statusKey == PROCESS_REJECTED) reject(changeId);
    }

    /** 审批通过：把变更后的内容写回需求，并逐字段留痕（对账与审批回调共用，幂等） */
    @Transactional(rollbackFor = Exception.class)
    public void approve(Long changeId) {
        Map<String, Object> c = requireRow(changeId);
        if (!"APPROVING".equals(str(c.get("status")))) return;
        Long requirementId = lng(c.get("requirement_id"));
        Map<String, Object> newContent = parseContent(c.get("new_content"));
        Map<String, Object> oldContent = parseContent(c.get("old_content"));
        Long approver = lastApprover(lng(c.get("process_id")));

        List<Object> args = new ArrayList<>();
        StringBuilder sql = new StringBuilder("UPDATE rdm_requirement SET ");
        boolean first = true;
        for (Map.Entry<String, String> e : FIELDS.entrySet()) {
            Object nv = newContent.get(e.getKey());
            if (nv == null || String.valueOf(nv).isBlank()) continue;
            String column = e.getValue();
            if ("description".equals(column) || "criteria".equals(column)) {
                nv = RdmHtml.sanitize(String.valueOf(nv));
            }
            String ov = str(oldContent.get(e.getKey()));
            if (ov != null && ov.equals(String.valueOf(nv))) continue;
            if (!first) sql.append(", ");
            sql.append(column).append(" = ?");
            args.add(String.valueOf(nv));
            first = false;
            requirementService.logChange(requirementId, approver, e.getKey(), ov, String.valueOf(nv),
                    "变更单 " + str(c.get("change_code")) + " 生效");
        }
        if (!first) {
            sql.append(" WHERE requirement_id = ?");
            args.add(requirementId);
            jdbcTemplate.update(sql.toString(), args.toArray());
        }
        jdbcTemplate.update("UPDATE rdm_requirement_change SET status = 'APPROVED', approved_by = ?, approve_time = NOW() WHERE change_id = ?",
                approver, changeId);
        notifyApproved(requirementId, c, approver);
    }

    /** 审批驳回 */
    @Transactional(rollbackFor = Exception.class)
    public void reject(Long changeId) {
        Map<String, Object> c = requireRow(changeId);
        if (!"APPROVING".equals(str(c.get("status")))) return;
        jdbcTemplate.update("UPDATE rdm_requirement_change SET status = 'REJECTED' WHERE change_id = ?", changeId);
        notify.send(lng(c.get("apply_by")), List.of(lng(c.get("apply_by"))),
                "【需求变更】驳回：" + str(c.get("change_code")),
                "关于需求 #" + lng(c.get("requirement_id")) + " 的变更单 " + str(c.get("change_code"))
                        + " 已被驳回，需求内容保持不变。");
    }

    /* ============================== 内部 ============================== */

    private Map<String, Object> requireRow(Long changeId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT * FROM rdm_requirement_change WHERE change_id = ?", changeId);
        if (rows.isEmpty()) throw new BusinessException("变更单不存在");
        return rows.get(0);
    }

    /** 需求当前正文快照 */
    private Map<String, Object> snapshot(Map<String, Object> req) {
        Map<String, Object> snap = new LinkedHashMap<>();
        snap.put("title", str(req.get("title")));
        snap.put("description", str(req.get("description")));
        snap.put("criteria", str(req.get("criteria")));
        snap.put("planFinish", str(req.get("plan_finish")));
        snap.put("iterationId", lng(req.get("iteration_id")));
        return snap;
    }

    private Map<String, Object> parseContent(Object json) {
        if (json == null) return Map.of();
        try {
            Map<String, Object> m = JSON.parseObject(String.valueOf(json), Map.class);
            return m == null ? Map.of() : m;
        } catch (Exception e) {
            return Map.of();
        }
    }

    /** 取流程里最后一个通过的人作为变更生效人 */
    private Long lastApprover(Long processId) {
        if (processId == null) return null;
        try {
            return jdbcTemplate.queryForObject("""
                    SELECT assignee_id FROM aoa_process_task
                    WHERE process_id = ? AND status = 'PASSED' ORDER BY task_id DESC LIMIT 1
                    """, Long.class, processId);
        } catch (Exception e) {
            return null;
        }
    }

    private Long deptIdOf(Long userId) {
        try {
            return jdbcTemplate.queryForObject("SELECT dept_id FROM aoa_user WHERE user_id = ?", Long.class, userId);
        } catch (Exception e) {
            return null;
        }
    }

    private void notifyApproved(Long requirementId, Map<String, Object> c, Long approver) {
        try {
            Map<String, Object> req = jdbcTemplate.queryForMap(
                    "SELECT req_code, title, create_by, owner_id FROM rdm_requirement WHERE requirement_id = ?", requirementId);
            notify.send(approver, List.of(lng(req.get("create_by")), lng(req.get("owner_id")), lng(c.get("apply_by"))),
                    "【需求变更】已生效：" + str(req.get("title")),
                    String.format("变更单 %s 审批通过，需求 %s 的内容已按变更更新。原因：%s",
                            str(c.get("change_code")), str(req.get("req_code")), str(c.get("reason"))));
        } catch (Exception e) {
            log.warn("变更生效通知失败 changeId={} : {}", c.get("change_id"), e.getMessage());
        }
    }

    private String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private Long lng(Object o) {
        if (o == null) return null;
        if (o instanceof Number n) return n.longValue();
        try {
            return Long.valueOf(String.valueOf(o).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
