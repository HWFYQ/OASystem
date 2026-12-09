package com.oacloud.ai.service;

import com.oacloud.ai.client.OaInternalClient;
import com.oacloud.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 表格数据回填：考勤明细要组装成“中文表头 + 真实数据行”，未知数据源和空结果都要报业务异常。
 * OA 内部客户端和 JdbcTemplate 都是 mock，不依赖真实 OA 服务。
 */
class AiTableDataServiceTest {

    @Test void attendanceRowsIncludeHeaderAndRealData() {
        var client = mock(OaInternalClient.class);
        var jdbc = mock(org.springframework.jdbc.core.JdbcTemplate.class);
        // 字段名对应 OA 考勤接口：statusName 是当日状态，holidayDays=0 表示当天没有请假
        when(client.monthAttendance(eq(1L), eq(2026), eq(10))).thenReturn(List.of(
                Map.of("attend_date", "2026-10-07", "weekOfday", "星期三", "statusName", "旷工",
                        "amStatusName", "旷工", "pmStatusName", "旷工", "holidayDays", 0, "remark", "未打卡")));
        var service = new AiTableDataService(client, jdbc);

        var rows = service.rows(1L, "ATTENDANCE", Map.of("year", 2026, "month", 10));
        // 共 2 行：第 0 行固定是中文表头，第 1 行才是数据；第 4 列是“当日状态”
        assertEquals(2, rows.size());
        assertEquals("日期", rows.get(0).get(0));
        assertEquals("2026-10-07", rows.get(1).get(0));
        assertEquals("旷工", rows.get(1).get(4));
    }

    @Test void rejectsUnknownSourceAndEmptyData() {
        var client = mock(OaInternalClient.class);
        var service = new AiTableDataService(client, mock(org.springframework.jdbc.core.JdbcTemplate.class));
        // SALARY 不在数据源白名单，直接拒绝，避免模型拼出任意表名
        assertThrows(BusinessException.class, () -> service.rows(1L, "SALARY", Map.of()));
        // 查询结果为空时同样报错，不能导出只有表头的空表
        when(client.myReceivedTasks(anyLong(), anyInt())).thenReturn(List.of());
        assertThrows(BusinessException.class, () -> service.rows(1L, "TASKS", Map.of()));
    }
}
