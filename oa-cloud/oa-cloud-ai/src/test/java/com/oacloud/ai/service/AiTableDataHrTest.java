package com.oacloud.ai.service;

import com.oacloud.ai.client.OaInternalClient;
import com.oacloud.common.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** 验证「所有人考勤统计」仅人事部可导出，且真的返回多行数据。 */
class AiTableDataHrTest {
    private AiTableDataService service;

    @BeforeEach void setup() {
        var ds = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        var jdbc = new JdbcTemplate(ds);
        jdbc.execute("CREATE TABLE aoa_user(user_id BIGINT PRIMARY KEY, user_realname VARCHAR(50), dept_id BIGINT, user_isoffice INT)");
        jdbc.execute("CREATE TABLE aoa_dept(dept_id BIGINT PRIMARY KEY, dept_name VARCHAR(50))");
        jdbc.execute("CREATE TABLE aoa_attends(attends_id BIGINT PRIMARY KEY, user_id BIGINT, month_ofyear VARCHAR(20), "
                + "am_status_key VARCHAR(10), pm_status_key VARCHAR(10), status_key VARCHAR(10), holiday_days DOUBLE)");
        jdbc.update("INSERT INTO aoa_dept VALUES(5,'人事部'),(2,'研发部')");
        jdbc.update("INSERT INTO aoa_user VALUES(7,'琪琪',5,1),(8,'李伟',2,1),(9,'离职者',5,0)");
        jdbc.update("INSERT INTO aoa_attends VALUES(1,7,'2026-10','11','10','10',0),(2,8,'2026-10','14','14','14',0),(3,9,'2026-10','11','10','10',0)");
        service = new AiTableDataService(mock(OaInternalClient.class), jdbc);
    }

    @Test void hrCanExportAllEmployees() {
        var rows = service.rows(7L, "ATTENDANCE_STATS",
                Map.of("period", "LAST_MONTH", "scope", "ALL"),
                List.of("姓名", "部门", "迟到次数"));
        // 表头 + 2 名在职员工（离职者被 user_isoffice=1 过滤）
        assertEquals(3, rows.size());
        assertEquals("姓名", rows.get(0).get(0));
        assertTrue(rows.stream().skip(1).anyMatch(r -> "李伟".equals(r.get(0)) && "研发部".equals(r.get(1))));
    }

    @Test void nonHrCannotExportAll() {
        assertThrows(BusinessException.class, () ->
                service.rows(8L, "ATTENDANCE_STATS",
                        Map.of("period", "LAST_MONTH", "scope", "ALL"), List.of("姓名")));
    }

    @Test void anyoneCanExportSelf() {
        var rows = service.rows(8L, "ATTENDANCE_STATS",
                Map.of("period", "LAST_MONTH"), List.of("姓名", "迟到次数"));
        assertEquals(2, rows.size());
        assertEquals("李伟", rows.get(1).get(0));
    }
}
