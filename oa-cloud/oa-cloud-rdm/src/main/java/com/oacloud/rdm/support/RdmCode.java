package com.oacloud.rdm.support;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * 工程业务单据编号生成器。
 * 规则：前缀 + yyyy(或 yyyyMM) + 四位流水，按前缀+日期段归零。
 */
@Component
@RequiredArgsConstructor
public class RdmCode {

    private final JdbcTemplate jdbcTemplate;

    private static final DateTimeFormatter YEAR = DateTimeFormatter.ofPattern("yyyy");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");

    /**
     * @param table  表名
     * @param column 编号列名
     * @param prefix 前缀，如 LX / HT / QZ
     * @param byYear true=按年归零 false=按月归零
     */
    public String next(String table, String column, String prefix, boolean byYear) {
        String seg = byYear ? LocalDate.now().format(YEAR) : LocalDate.now().format(MONTH);
        String like = prefix + seg + "%";
        Integer cnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE " + column + " LIKE ?", Integer.class, like);
        int seq = (cnt == null ? 0 : cnt) + 1;
        return String.format("%s%s%04d", prefix, seg, seq);
    }
}
