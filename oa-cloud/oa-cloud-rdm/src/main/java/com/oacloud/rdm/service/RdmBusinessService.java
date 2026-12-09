package com.oacloud.rdm.service;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.support.RdmCode;
import com.oacloud.rdm.support.RdmScope;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 经营开发：线索跟踪 → 投标管理（含保证金台账）。
 *
 * <p>数据范围：线索/投标不挂项目小组，无法走 visibleProjectIds 口径，
 * 统一按「data_scope=ALL 看全部，否则仅看自己创建的」控制。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmBusinessService {

    private final JdbcTemplate jdbcTemplate;
    private final RdmCode code;
    private final RdmScope scope;

    /* ==================== 线索 ==================== */

    public List<Map<String, Object>> leads(Long userId, String status, String keyword) {
        StringBuilder sql = new StringBuilder("""
                SELECT l.*, u.user_realname AS follow_user_name, b.bid_code, b.result AS bid_result
                FROM rdm_project_lead l
                LEFT JOIN aoa_user u ON u.user_id = l.follow_user_id
                LEFT JOIN rdm_project_bid b ON b.bid_id = l.bid_id
                WHERE 1 = 1
                """);
        java.util.List<Object> args = new java.util.ArrayList<>();
        if (!scope.isAllScope(userId)) {
            sql.append(" AND l.create_by = ?");
            args.add(userId);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND l.status = ?");
            args.add(status);
        }
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (l.project_name LIKE ? OR l.owner_name LIKE ?)");
            args.add("%" + keyword + "%");
            args.add("%" + keyword + "%");
        }
        sql.append(" ORDER BY l.lead_id DESC");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    @Transactional(rollbackFor = Exception.class)
    public Long createLead(Long userId, Map<String, Object> p) {
        String leadCode = code.next("rdm_project_lead", "lead_code", "XS", true);
        jdbcTemplate.update("""
                INSERT INTO rdm_project_lead (lead_code, project_name, owner_name, source, region, estimated_amount,
                        follow_user_id, follow_note, status, create_by)
                VALUES (?,?,?,?,?,?,?,?,'FOLLOWING',?)
                """, leadCode, str(p.get("projectName")), str(p.get("ownerName")), str(p.get("source")),
                str(p.get("region")), dec(p.get("estimatedAmount")), lng(p.get("followUserId")),
                str(p.get("followNote")), userId);
        return jdbcTemplate.queryForObject("SELECT lead_id FROM rdm_project_lead WHERE lead_code = ?", Long.class, leadCode);
    }

    /**
     * 漏斗统计：让线索页顶栏能直接看出经营盘子有多大。
     * 金额同时给出「在跟」和「已转化」两个口径——只看总额看不出转化质量。
     */
    public Map<String, Object> leadStats(Long userId) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        java.util.List<Object> args = new java.util.ArrayList<>();
        if (!scope.isAllScope(userId)) {
            where.append(" AND create_by = ?");
            args.add(userId);
        }
        Map<String, Object> stat = new java.util.LinkedHashMap<>();
        stat.put("total", 0L);
        stat.put("following", 0L);
        stat.put("converted", 0L);
        stat.put("givenUp", 0L);
        stat.put("estimatedAmount", BigDecimal.ZERO);
        stat.put("convertedAmount", BigDecimal.ZERO);

        jdbcTemplate.query("""
                SELECT status, COUNT(*) AS cnt, IFNULL(SUM(estimated_amount), 0) AS amt
                FROM rdm_project_lead
                """ + where + " GROUP BY status", rs -> {
            long cnt = rs.getLong("cnt");
            BigDecimal amt = rs.getBigDecimal("amt");
            if (amt == null) amt = BigDecimal.ZERO;
            String status = rs.getString("status");
            stat.put("total", (Long) stat.get("total") + cnt);
            stat.put("estimatedAmount", ((BigDecimal) stat.get("estimatedAmount")).add(amt));
            switch (status == null ? "" : status) {
                case "FOLLOWING" -> stat.put("following", cnt);
                case "CONVERTED" -> {
                    stat.put("converted", cnt);
                    stat.put("convertedAmount", ((BigDecimal) stat.get("convertedAmount")).add(amt));
                }
                case "GIVEN_UP" -> stat.put("givenUp", cnt);
                default -> { }
            }
        }, args.toArray());

        long total = (Long) stat.get("total");
        long converted = (Long) stat.get("converted");
        // 转化率按条数算，保留一位小数
        stat.put("convertRate", total == 0 ? 0d : Math.round(converted * 1000.0 / total) / 10.0);
        return stat;
    }

    /** 线索详情：基本信息 + 跟进时间线 + 关联投标 */
    public Map<String, Object> leadDetail(Long userId, Long leadId) {
        Map<String, Object> lead = jdbcTemplate.queryForMap("""
                SELECT l.*, u.user_realname AS follow_user_name,
                       b.bid_code, b.bid_amount, b.bond_amount, b.bond_status, b.bid_date,
                       b.result AS bid_result, b.win_amount
                FROM rdm_project_lead l
                LEFT JOIN aoa_user u ON u.user_id = l.follow_user_id
                LEFT JOIN rdm_project_bid b ON b.bid_id = l.bid_id
                WHERE l.lead_id = ?
                """, leadId);
        assertVisible(userId, lead);
        lead.put("follows", jdbcTemplate.queryForList("""
                SELECT f.*, u.user_realname AS create_by_name
                FROM rdm_lead_follow f
                LEFT JOIN aoa_user u ON u.user_id = f.create_by
                WHERE f.lead_id = ?
                ORDER BY f.create_time DESC, f.follow_id DESC
                """, leadId));
        return lead;
    }

    /**
     * 追加一条跟进记录。
     *
     * <p>以前是覆盖写 follow_note，第二次跟进就把第一次的内容冲掉了。
     * 现在每次追加一行，线索主表的 follow_note 只保留最近一次的摘要。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public void addFollow(Long userId, Long leadId, Map<String, Object> p) {
        Map<String, Object> lead = jdbcTemplate.queryForMap(
                "SELECT status, create_by FROM rdm_project_lead WHERE lead_id = ?", leadId);
        String from = str(lead.get("status"));
        String to = str(p.get("status"));
        boolean changed = to != null && !to.isBlank() && !to.equals(from);
        if (changed && "CONVERTED".equals(to)) {
            throw new BusinessException("转投标请走「转投标」操作，会同时生成投标台账记录");
        }
        String content = str(p.get("content"));
        if (content == null || content.isBlank()) throw new BusinessException("跟进内容不能为空");

        if (changed) {
            jdbcTemplate.update("UPDATE rdm_project_lead SET status = ?, follow_note = ? WHERE lead_id = ?",
                    to, content, leadId);
        } else {
            jdbcTemplate.update("UPDATE rdm_project_lead SET follow_note = ? WHERE lead_id = ?", content, leadId);
        }
        jdbcTemplate.update("""
                INSERT INTO rdm_lead_follow (lead_id, action, content, status_from, status_to, create_by)
                VALUES (?,?,?,?,?,?)
                """, leadId, changed ? "STATUS" : "NOTE", content, from, changed ? to : null, userId);
    }

    /** 非 ALL 数据范围只能看自己创建的线索 */
    private void assertVisible(Long userId, Map<String, Object> lead) {
        if (scope.isAllScope(userId)) return;
        Object owner = lead.get("create_by");
        if (owner == null || !String.valueOf(owner).equals(String.valueOf(userId))) {
            throw new BusinessException("无权查看该线索");
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateLead(Map<String, Object> p) {
        Long id = lng(p.get("leadId"));
        if (id == null) throw new BusinessException("线索ID不能为空");
        jdbcTemplate.update("""
                UPDATE rdm_project_lead SET project_name = IFNULL(?, project_name), owner_name = IFNULL(?, owner_name),
                       source = IFNULL(?, source), region = IFNULL(?, region),
                       estimated_amount = IFNULL(?, estimated_amount), follow_user_id = IFNULL(?, follow_user_id),
                       follow_note = IFNULL(?, follow_note), status = IFNULL(?, status)
                WHERE lead_id = ?
                """, str(p.get("projectName")), str(p.get("ownerName")), str(p.get("source")),
                str(p.get("region")), dec(p.get("estimatedAmount")), lng(p.get("followUserId")),
                str(p.get("followNote")), str(p.get("status")), id);
    }

    /** 线索转投标 */
    @Transactional(rollbackFor = Exception.class)
    public Long convertToBid(Long leadId, Map<String, Object> p) {
        Map<String, Object> lead = jdbcTemplate.queryForMap("SELECT * FROM rdm_project_lead WHERE lead_id = ?", leadId);
        String bidCode = code.next("rdm_project_bid", "bid_code", "TB", true);
        jdbcTemplate.update("""
                INSERT INTO rdm_project_bid (bid_code, project_name, lead_id, owner_name, bid_amount, bond_amount,
                        bond_status, bid_date, result, create_by)
                VALUES (?,?,?,?,?,?,IFNULL(?,'NONE'),?,'PENDING',?)
                """, bidCode, str(lead.get("project_name")), leadId, str(lead.get("owner_name")),
                dec(p.get("bidAmount")), dec(p.get("bondAmount")), str(p.get("bondStatus")),
                str(p.get("bidDate")), lng(lead.get("create_by")));
        Long bidId = jdbcTemplate.queryForObject("SELECT bid_id FROM rdm_project_bid WHERE bid_code = ?", Long.class, bidCode);
        jdbcTemplate.update("UPDATE rdm_project_lead SET status = 'CONVERTED', bid_id = ? WHERE lead_id = ?", bidId, leadId);

        // 留痕：时间线上要能看出什么时候、以多少报价转过去的
        Long operator = lng(lead.get("follow_user_id"));
        if (operator == null) operator = lng(lead.get("create_by"));
        BigDecimal bidAmount = dec(p.get("bidAmount"));
        jdbcTemplate.update("""
                INSERT INTO rdm_lead_follow (lead_id, action, content, status_from, status_to, create_by)
                VALUES (?, 'CONVERT', ?, 'FOLLOWING', 'CONVERTED', ?)
                """, leadId, "转入投标台账 " + bidCode + (bidAmount == null ? "" : "，投标报价 " + bidAmount), operator);
        return bidId;
    }

    /* ==================== 投标 ==================== */

    public List<Map<String, Object>> bids(Long userId, String result, String keyword) {
        StringBuilder sql = new StringBuilder("""
                SELECT b.*, DATEDIFF(b.bond_due_date, CURDATE()) AS bond_due_days
                FROM rdm_project_bid b WHERE 1 = 1
                """);
        java.util.List<Object> args = new java.util.ArrayList<>();
        if (!scope.isAllScope(userId)) {
            sql.append(" AND b.create_by = ?");
            args.add(userId);
        }
        if (result != null && !result.isBlank()) {
            sql.append(" AND b.result = ?");
            args.add(result);
        }
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (b.project_name LIKE ? OR b.owner_name LIKE ?)");
            args.add("%" + keyword + "%");
            args.add("%" + keyword + "%");
        }
        sql.append(" ORDER BY b.bid_id DESC");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    @Transactional(rollbackFor = Exception.class)
    public Long createBid(Long userId, Map<String, Object> p) {
        String bidCode = code.next("rdm_project_bid", "bid_code", "TB", true);
        jdbcTemplate.update("""
                INSERT INTO rdm_project_bid (bid_code, project_name, lead_id, owner_name, bid_amount, bond_amount,
                        bond_status, bond_paid_date, bond_due_date, bid_date, result, remark, create_by)
                VALUES (?,?,?,?,?,?,IFNULL(?,'NONE'),?,?,?,'PENDING',?,?)
                """, bidCode, str(p.get("projectName")), lng(p.get("leadId")), str(p.get("ownerName")),
                dec(p.get("bidAmount")), dec(p.get("bondAmount")), str(p.get("bondStatus")),
                str(p.get("bondPaidDate")), str(p.get("bondDueDate")), str(p.get("bidDate")),
                str(p.get("remark")), userId);
        return jdbcTemplate.queryForObject("SELECT bid_id FROM rdm_project_bid WHERE bid_code = ?", Long.class, bidCode);
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateBid(Map<String, Object> p) {
        Long id = lng(p.get("bidId"));
        if (id == null) throw new BusinessException("投标ID不能为空");
        jdbcTemplate.update("""
                UPDATE rdm_project_bid SET project_name = IFNULL(?, project_name), owner_name = IFNULL(?, owner_name),
                       bid_amount = IFNULL(?, bid_amount), bond_amount = IFNULL(?, bond_amount),
                       bond_status = IFNULL(?, bond_status), bond_paid_date = IFNULL(?, bond_paid_date),
                       bond_due_date = IFNULL(?, bond_due_date), bid_date = IFNULL(?, bid_date),
                       result = IFNULL(?, result), win_amount = IFNULL(?, win_amount), remark = IFNULL(?, remark)
                WHERE bid_id = ?
                """, str(p.get("projectName")), str(p.get("ownerName")), dec(p.get("bidAmount")),
                dec(p.get("bondAmount")), str(p.get("bondStatus")), str(p.get("bondPaidDate")),
                str(p.get("bondDueDate")), str(p.get("bidDate")), str(p.get("result")),
                dec(p.get("winAmount")), str(p.get("remark")), id);
    }

    /** 保证金台账：已付未退且临近到期（30天内）的提醒口径由后端算好 */
    public Map<String, Object> bondSummary(Long userId) {
        String ownerFilter = scope.isAllScope(userId) ? "" : " AND create_by = " + userId;
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        BigDecimal paid = jdbcTemplate.queryForObject(
                "SELECT IFNULL(SUM(bond_amount),0) FROM rdm_project_bid WHERE bond_status = 'PAID'" + ownerFilter, BigDecimal.class);
        BigDecimal returned = jdbcTemplate.queryForObject(
                "SELECT IFNULL(SUM(bond_amount),0) FROM rdm_project_bid WHERE bond_status = 'RETURNED'" + ownerFilter, BigDecimal.class);
        Integer dueSoon = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_project_bid WHERE bond_status = 'PAID' AND bond_due_date IS NOT NULL " +
                        "AND bond_due_date BETWEEN CURDATE() AND DATE_ADD(CURDATE(), INTERVAL 30 DAY)" + ownerFilter, Integer.class);
        m.put("paidAmount", paid == null ? BigDecimal.ZERO : paid);
        m.put("returnedAmount", returned == null ? BigDecimal.ZERO : returned);
        m.put("dueSoonCount", dueSoon == null ? 0 : dueSoon);
        m.put("asOfDate", LocalDate.now().toString());
        return m;
    }

    /* ==================== 工具 ==================== */

    private String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private Long lng(Object o) {
        if (o == null || String.valueOf(o).isBlank()) return null;
        return Long.valueOf(String.valueOf(o));
    }

    private BigDecimal dec(Object o) {
        if (o == null || String.valueOf(o).isBlank()) return null;
        try {
            return new BigDecimal(String.valueOf(o));
        } catch (Exception e) {
            return null;
        }
    }
}
