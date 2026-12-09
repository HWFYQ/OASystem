package com.oacloud.rdm.service;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.support.RdmCode;
import com.oacloud.rdm.support.RdmHtml;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 需求模板库。
 *
 * <p>把"功能需求应该写清楚背景/目标/流程"这种要求，做成可以直接套的模板，
 * 比写在规范文档里有效——提需求的人是看着模板填的，不是背完规范再写。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmRequirementTemplateService {

    private final JdbcTemplate jdbcTemplate;
    private final RdmCode code;

    public List<Map<String, Object>> list(String keyword) {
        StringBuilder sql = new StringBuilder("""
                SELECT t.*, u.user_realname AS create_name
                FROM rdm_requirement_template t
                LEFT JOIN aoa_user u ON u.user_id = t.create_by
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (t.name LIKE ? OR t.title_tpl LIKE ?)");
            args.add("%" + keyword + "%");
            args.add("%" + keyword + "%");
        }
        sql.append(" ORDER BY t.use_count DESC, t.template_id");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    public Long create(Map<String, Object> p, Long userId) {
        String name = p.get("name") == null ? null : String.valueOf(p.get("name")).trim();
        if (name == null || name.isBlank()) throw new BusinessException("请填写模板名称");
        String templateCode = code.next("rdm_requirement_template", "template_code", "TPL", true);
        jdbcTemplate.update("""
                INSERT INTO rdm_requirement_template (template_code, name, req_type, priority, source,
                        title_tpl, description, criteria, create_by)
                VALUES (?,?,?,?,?,?,?,?,?)
                """, templateCode, name,
                p.get("reqType") == null ? "FUNC" : String.valueOf(p.get("reqType")),
                p.get("priority") == null ? "MEDIUM" : String.valueOf(p.get("priority")),
                p.get("source") == null ? "INTERNAL" : String.valueOf(p.get("source")),
                p.get("titleTpl") == null ? null : String.valueOf(p.get("titleTpl")),
                RdmHtml.sanitize(p.get("description") == null ? null : String.valueOf(p.get("description"))),
                RdmHtml.sanitize(p.get("criteria") == null ? null : String.valueOf(p.get("criteria"))),
                userId);
        return jdbcTemplate.queryForObject(
                "SELECT template_id FROM rdm_requirement_template WHERE template_code = ?", Long.class, templateCode);
    }

    /** 套用：返回模板内容给前端填表，同时记一次使用（用得多的模板自然排前面） */
    public Map<String, Object> apply(Long id) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT * FROM rdm_requirement_template WHERE template_id = ?", id);
        if (rows.isEmpty()) throw new BusinessException("模板不存在");
        Map<String, Object> t = rows.get(0);
        jdbcTemplate.update("UPDATE rdm_requirement_template SET use_count = use_count + 1 WHERE template_id = ?", id);
        Map<String, Object> res = new java.util.LinkedHashMap<>();
        res.put("templateId", id);
        res.put("name", t.get("name"));
        res.put("reqType", t.get("req_type"));
        res.put("priority", t.get("priority"));
        res.put("source", t.get("source"));
        res.put("title", t.get("title_tpl"));
        res.put("description", t.get("description"));
        res.put("criteria", t.get("criteria"));
        return res;
    }

    public void remove(Long id) {
        jdbcTemplate.update("DELETE FROM rdm_requirement_template WHERE template_id = ?", id);
    }
}
